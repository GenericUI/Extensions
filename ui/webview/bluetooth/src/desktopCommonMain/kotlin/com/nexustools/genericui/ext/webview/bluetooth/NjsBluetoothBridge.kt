package com.nexustools.genericui.ext.webview.bluetooth

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.bluetooth.BluetoothException
import com.nexustools.knode.bluetooth.BluetoothExtension
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.ArrayBuffer
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Float32Array
import com.nexustools.njs.runtime.Float64Array
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSNumber
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint16Array
import com.nexustools.njs.runtime.Uint32Array
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Undefined

/**
 * Installs W3C Web Bluetooth APIs (`navigator.bluetooth`, `Bluetooth`, `BluetoothDevice`,
 * `BluetoothRemoteGATTServer`, `BluetoothRemoteGATTService`, `BluetoothRemoteGATTCharacteristic`,
 * `BluetoothRemoteGATTDescriptor`, `BluetoothCharacteristicProperties`, `BluetoothUUID`) onto an
 * isolated desktop WebView NJS worker runtime.
 */
internal class NjsBluetoothBridge(
    private val context: WebViewWorkerPluginContext
) {
    private val jsGlobal = context.jsGlobal

    private class DeviceEntry(
        val id: String,
        var name: String?,
        var connected: Boolean,
        val jsDevice: GenericObject,
        val jsGatt: GenericObject
    ) {
        val servicesByUuid = LinkedHashMap<String, GenericObject>()
        val characteristicsByKey = LinkedHashMap<String, CharEntry>()
        val descriptorsByKey = LinkedHashMap<String, DescEntry>()
    }

    private class CharEntry(
        val deviceId: String,
        val serviceUuid: String,
        val uuid: String,
        val jsChar: GenericObject,
        var lastValue: BaseObject = Null
    )

    private class DescEntry(
        val deviceId: String,
        val serviceUuid: String,
        val charUuid: String,
        val uuid: String,
        val jsDesc: GenericObject,
        var lastValue: BaseObject = Null
    )

    private lateinit var bluetoothCtor: AbstractFunction
    private lateinit var bluetoothDeviceCtor: AbstractFunction
    private lateinit var gattServerCtor: AbstractFunction
    private lateinit var gattServiceCtor: AbstractFunction
    private lateinit var gattCharCtor: AbstractFunction
    private lateinit var gattDescCtor: AbstractFunction
    private lateinit var charPropsCtor: AbstractFunction

    private val deviceEntries = LinkedHashMap<String, DeviceEntry>()
    private var docEpoch: Int = 0
    private var pendingAsyncOps: Int = 0

    fun install() {
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()

        bluetoothCtor = illegalCtor("Bluetooth", eventTargetProto)
        bluetoothDeviceCtor = illegalCtor("BluetoothDevice", eventTargetProto)
        gattServerCtor = illegalCtor("BluetoothRemoteGATTServer")
        gattServiceCtor = illegalCtor("BluetoothRemoteGATTService", eventTargetProto)
        gattCharCtor = illegalCtor("BluetoothRemoteGATTCharacteristic", eventTargetProto)
        gattDescCtor = illegalCtor("BluetoothRemoteGATTDescriptor")
        charPropsCtor = illegalCtor("BluetoothCharacteristicProperties")

        val btUuidObj = buildBluetoothUuidHelper()

        for ((name, value) in listOf(
            "Bluetooth" to bluetoothCtor,
            "BluetoothDevice" to bluetoothDeviceCtor,
            "BluetoothRemoteGATTServer" to gattServerCtor,
            "BluetoothRemoteGATTService" to gattServiceCtor,
            "BluetoothRemoteGATTCharacteristic" to gattCharCtor,
            "BluetoothRemoteGATTDescriptor" to gattDescCtor,
            "BluetoothCharacteristicProperties" to charPropsCtor,
            "BluetoothUUID" to btUuidObj
        )) {
            jsGlobal.setHidden(name, value)
            context.windowObj.setHidden(name, value)
        }

        val bluetoothObj = buildNavigatorBluetoothObject()
        val navObj = context.windowObj.get("navigator", Scopable.OR_NULL) as? GenericObject
        navObj?.defineProperty("bluetooth", fn("get_bluetooth") { _, _ -> bluetoothObj }, jsGlobal.NOOP)

        context.addHostEventListener(BluetoothWebViewFeaturePlugin.PLUGIN_ID) { eventName, payload ->
            if (payload == null) return@addHostEventListener
            when (eventName) {
                BluetoothWebViewFeaturePlugin.EVT_CHARACTERISTIC_CHANGED -> handleCharacteristicChangedEvent(payload)
                BluetoothWebViewFeaturePlugin.EVT_DISCONNECTED -> handleDisconnectedEvent(payload)
            }
        }
    }

    fun hasPendingAsyncWork(): Boolean = pendingAsyncOps > 0

    fun resetForNewDocument() {
        docEpoch++
        pendingAsyncOps = 0
        deviceEntries.clear()
    }

    private fun buildNavigatorBluetoothObject(): GenericObject {
        val bt = GenericObject(bluetoothCtor, jsGlobal)
        context.events.attachEventTargetMethods(bt, bt)

        bt.setHidden("getAvailability", fn("getAvailability") { _, _ ->
            asyncHostPromise {
                val res = context.sendHostPluginRequest(
                    BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                    BluetoothWebViewFeaturePlugin.CMD_GET_AVAILABILITY,
                    null
                )
                val avail = unwrapOkOrThrow(res).asBoolean(false)
                jsGlobal.wrap(avail)
            }
        })

        bt.setHidden("getDevices", fn("getDevices") { _, _ ->
            asyncHostPromise {
                val res = context.sendHostPluginRequest(
                    BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                    BluetoothWebViewFeaturePlugin.CMD_GET_DEVICES,
                    null
                )
                val list = unwrapOkOrThrow(res).arrayElements
                val arr = Array<BaseObject?>(list.size) { idx -> getOrCreateDevice(list[idx]).jsDevice }
                GenericArray(jsGlobal, jsGlobal.Array, arr)
            }
        })

        bt.setHidden("requestDevice", fn("requestDevice") { _, params ->
            asyncHostPromise {
                val rawOpts = params.getOrNull(0)
                val payload = parseRequestDeviceOptions(rawOpts)
                val res = context.sendHostPluginRequest(
                    BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                    BluetoothWebViewFeaturePlugin.CMD_REQUEST_DEVICE,
                    payload
                )
                val devVal = unwrapOkOrThrow(res)
                getOrCreateDevice(devVal).jsDevice
            }
        })

        return bt
    }

    private fun getOrCreateDevice(devVal: BinaryValue): DeviceEntry {
        val id = devVal["id"]?.asString().orEmpty()
        val name = devVal["name"]?.takeIf { !it.isNull }?.asString()
        val connected = devVal["connected"]?.asBoolean(false) == true

        val existing = deviceEntries[id]
        if (existing != null) {
            if (name != null) {
                existing.name = name
                existing.jsDevice.set("name", jsGlobal.wrap(name))
            }
            existing.connected = connected
            return existing
        }

        val devObj = GenericObject(bluetoothDeviceCtor, jsGlobal)
        val gattObj = GenericObject(gattServerCtor, jsGlobal)
        val entry = DeviceEntry(
            id = id,
            name = name,
            connected = connected,
            jsDevice = devObj,
            jsGatt = gattObj
        )
        deviceEntries[id] = entry

        context.events.attachEventTargetMethods(devObj, devObj)
        devObj.setHidden("ongattserverdisconnected", Null)
        devObj.defineProperty("id", fn("get_id") { _, _ -> jsGlobal.wrap(entry.id) }, jsGlobal.NOOP)
        devObj.defineProperty("name", fn("get_name") { _, _ ->
            entry.name?.let { jsGlobal.wrap(it) } ?: Null
        }, jsGlobal.NOOP)
        devObj.defineProperty("gatt", fn("get_gatt") { _, _ -> gattObj }, jsGlobal.NOOP)
        devObj.defineProperty("watchingAdvertisements", fn("get_watchingAdvertisements") { _, _ ->
            jsGlobal.wrap(false)
        }, jsGlobal.NOOP)
        devObj.setHidden("forget", fn("forget") { _, _ ->
            asyncHostPromise {
                context.sendHostPluginRequest(
                    BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                    BluetoothWebViewFeaturePlugin.CMD_FORGET_DEVICE,
                    BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString(entry.id)))
                )
                deviceEntries.remove(entry.id)
                Undefined
            }
        })

        gattObj.defineProperty("device", fn("get_device") { _, _ -> devObj }, jsGlobal.NOOP)
        gattObj.defineProperty("connected", fn("get_connected") { _, _ ->
            jsGlobal.wrap(entry.connected)
        }, jsGlobal.NOOP)

        gattObj.setHidden("connect", fn("connect") { _, _ ->
            asyncHostPromise {
                val res = context.sendHostPluginRequest(
                    BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                    BluetoothWebViewFeaturePlugin.CMD_CONNECT,
                    BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString(entry.id)))
                )
                val updated = unwrapOkOrThrow(res)
                entry.connected = updated["connected"]?.asBoolean(true) ?: true
                gattObj
            }
        })

        gattObj.setHidden("disconnect", fn("disconnect") { _, _ ->
            val wasConnected = entry.connected
            entry.connected = false
            context.sendHostPluginRequest(
                BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                BluetoothWebViewFeaturePlugin.CMD_DISCONNECT,
                BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString(entry.id)))
            )
            if (wasConnected) {
                context.scheduler.queueMicrotask {
                    context.events.dispatchSimpleEvent(devObj, "gattserverdisconnected")
                }
            }
            Undefined
        })

        gattObj.setHidden("getPrimaryService", fn("getPrimaryService") { _, params ->
            asyncHostPromise {
                if (!entry.connected) {
                    throwDomError("NetworkError", "GATT Server is disconnected. Cannot retrieve services.")
                }
                val svcUuid = requireUuidArg(params.getOrNull(0), "getPrimaryService")
                val res = context.sendHostPluginRequest(
                    BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                    BluetoothWebViewFeaturePlugin.CMD_GET_PRIMARY_SERVICES,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "deviceId" to BinaryValue.ofString(entry.id),
                            "serviceUuid" to BinaryValue.ofString(svcUuid)
                        )
                    )
                )
                val list = unwrapOkOrThrow(res).arrayElements
                val first = list.firstOrNull()
                    ?: throwDomError("NotFoundError", "No Services matching UUID $svcUuid found in Device.")
                getOrCreateService(entry, first)
            }
        })

        gattObj.setHidden("getPrimaryServices", fn("getPrimaryServices") { _, params ->
            asyncHostPromise {
                if (!entry.connected) {
                    throwDomError("NetworkError", "GATT Server is disconnected. Cannot retrieve services.")
                }
                val svcUuid = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
                    ?.let { requireUuidArg(it, "getPrimaryServices") }
                val reqMap = linkedMapOf<String, BinaryValue>(
                    "deviceId" to BinaryValue.ofString(entry.id)
                )
                if (!svcUuid.isNullOrBlank()) {
                    reqMap["serviceUuid"] = BinaryValue.ofString(svcUuid)
                }
                val res = context.sendHostPluginRequest(
                    BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                    BluetoothWebViewFeaturePlugin.CMD_GET_PRIMARY_SERVICES,
                    BinaryValue.ofObject(reqMap)
                )
                val list = unwrapOkOrThrow(res).arrayElements
                val arr = Array<BaseObject?>(list.size) { i -> getOrCreateService(entry, list[i]) }
                GenericArray(jsGlobal, jsGlobal.Array, arr)
            }
        })

        return entry
    }

    private fun getOrCreateService(entry: DeviceEntry, svcVal: BinaryValue): GenericObject {
        val uuid = svcVal["uuid"]?.asString().orEmpty()
        entry.servicesByUuid[uuid]?.let { return it }

        val isPrimary = svcVal["isPrimary"]?.asBoolean(true) ?: true
        val svcObj = GenericObject(gattServiceCtor, jsGlobal)
        context.events.attachEventTargetMethods(svcObj, svcObj)
        svcObj.defineProperty("device", fn("get_device") { _, _ -> entry.jsDevice }, jsGlobal.NOOP)
        svcObj.defineProperty("uuid", fn("get_uuid") { _, _ -> jsGlobal.wrap(uuid) }, jsGlobal.NOOP)
        svcObj.defineProperty("isPrimary", fn("get_isPrimary") { _, _ -> jsGlobal.wrap(isPrimary) }, jsGlobal.NOOP)

        svcObj.setHidden("getCharacteristic", fn("getCharacteristic") { _, params ->
            asyncHostPromise {
                if (!entry.connected) {
                    throwDomError("NetworkError", "GATT Server is disconnected. Cannot retrieve characteristics.")
                }
                val charUuid = requireUuidArg(params.getOrNull(0), "getCharacteristic")
                val res = context.sendHostPluginRequest(
                    BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                    BluetoothWebViewFeaturePlugin.CMD_GET_CHARACTERISTICS,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "deviceId" to BinaryValue.ofString(entry.id),
                            "serviceUuid" to BinaryValue.ofString(uuid),
                            "characteristicUuid" to BinaryValue.ofString(charUuid)
                        )
                    )
                )
                val list = unwrapOkOrThrow(res).arrayElements
                val first = list.firstOrNull()
                    ?: throwDomError("NotFoundError", "No Characteristics matching UUID $charUuid found in Service $uuid.")
                getOrCreateCharacteristic(entry, svcObj, uuid, first).jsChar
            }
        })

        svcObj.setHidden("getCharacteristics", fn("getCharacteristics") { _, params ->
            asyncHostPromise {
                if (!entry.connected) {
                    throwDomError("NetworkError", "GATT Server is disconnected. Cannot retrieve characteristics.")
                }
                val charUuid = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
                    ?.let { requireUuidArg(it, "getCharacteristics") }
                val reqMap = linkedMapOf<String, BinaryValue>(
                    "deviceId" to BinaryValue.ofString(entry.id),
                    "serviceUuid" to BinaryValue.ofString(uuid)
                )
                if (!charUuid.isNullOrBlank()) {
                    reqMap["characteristicUuid"] = BinaryValue.ofString(charUuid)
                }
                val res = context.sendHostPluginRequest(
                    BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                    BluetoothWebViewFeaturePlugin.CMD_GET_CHARACTERISTICS,
                    BinaryValue.ofObject(reqMap)
                )
                val list = unwrapOkOrThrow(res).arrayElements
                val arr = Array<BaseObject?>(list.size) { i ->
                    getOrCreateCharacteristic(entry, svcObj, uuid, list[i]).jsChar
                }
                GenericArray(jsGlobal, jsGlobal.Array, arr)
            }
        })

        entry.servicesByUuid[uuid] = svcObj
        return svcObj
    }

    private fun getOrCreateCharacteristic(
        entry: DeviceEntry,
        svcObj: GenericObject,
        svcUuid: String,
        charVal: BinaryValue
    ): CharEntry {
        val charUuid = charVal["uuid"]?.asString().orEmpty()
        val key = "${svcUuid.lowercase()}|${charUuid.lowercase()}"
        entry.characteristicsByKey[key]?.let { return it }

        val charObj = GenericObject(gattCharCtor, jsGlobal)
        val cEntry = CharEntry(
            deviceId = entry.id,
            serviceUuid = svcUuid,
            uuid = charUuid,
            jsChar = charObj
        )
        entry.characteristicsByKey[key] = cEntry

        context.events.attachEventTargetMethods(charObj, charObj)
        charObj.setHidden("oncharacteristicvaluechanged", Null)

        val propsObj = buildPropertiesObject(charVal["properties"])
        charObj.defineProperty("service", fn("get_service") { _, _ -> svcObj }, jsGlobal.NOOP)
        charObj.defineProperty("uuid", fn("get_uuid") { _, _ -> jsGlobal.wrap(charUuid) }, jsGlobal.NOOP)
        charObj.defineProperty("properties", fn("get_properties") { _, _ -> propsObj }, jsGlobal.NOOP)
        charObj.defineProperty("value", fn("get_value") { _, _ -> cEntry.lastValue }, jsGlobal.NOOP)

        charObj.setHidden("readValue", fn("readValue") { _, _ ->
            asyncHostPromise {
                if (!entry.connected) {
                    throwDomError("NetworkError", "GATT Server is disconnected. Cannot read characteristic.")
                }
                val res = context.sendHostPluginRequest(
                    BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                    BluetoothWebViewFeaturePlugin.CMD_READ_CHAR,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "deviceId" to BinaryValue.ofString(entry.id),
                            "serviceUuid" to BinaryValue.ofString(svcUuid),
                            "characteristicUuid" to BinaryValue.ofString(charUuid)
                        )
                    )
                )
                val bytes = unwrapOkOrThrow(res).bytesOrNull() ?: ByteArray(0)
                val dv = createDataViewFromBytes(bytes)
                cEntry.lastValue = dv
                dv
            }
        })

        val writeFn: (Boolean) -> AbstractFunction = { withResp ->
            fn(if (withResp) "writeValueWithResponse" else "writeValueWithoutResponse") { _, params ->
                asyncHostPromise {
                    if (!entry.connected) {
                        throwDomError("NetworkError", "GATT Server is disconnected. Cannot write characteristic.")
                    }
                    val bytes = extractBufferSource(params.getOrNull(0))
                    val res = context.sendHostPluginRequest(
                        BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                        BluetoothWebViewFeaturePlugin.CMD_WRITE_CHAR,
                        BinaryValue.ofObject(
                            linkedMapOf(
                                "deviceId" to BinaryValue.ofString(entry.id),
                                "serviceUuid" to BinaryValue.ofString(svcUuid),
                                "characteristicUuid" to BinaryValue.ofString(charUuid),
                                "value" to BinaryValue.ofBytes(bytes),
                                "withResponse" to BinaryValue.ofBoolean(withResp)
                            )
                        )
                    )
                    unwrapOkOrThrow(res)
                    Undefined
                }
            }
        }
        charObj.setHidden("writeValue", writeFn(true))
        charObj.setHidden("writeValueWithResponse", writeFn(true))
        charObj.setHidden("writeValueWithoutResponse", writeFn(false))

        charObj.setHidden("startNotifications", fn("startNotifications") { _, _ ->
            asyncHostPromise {
                if (!entry.connected) {
                    throwDomError("NetworkError", "GATT Server is disconnected. Cannot start notifications.")
                }
                val res = context.sendHostPluginRequest(
                    BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                    BluetoothWebViewFeaturePlugin.CMD_START_NOTIFICATIONS,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "deviceId" to BinaryValue.ofString(entry.id),
                            "serviceUuid" to BinaryValue.ofString(svcUuid),
                            "characteristicUuid" to BinaryValue.ofString(charUuid)
                        )
                    )
                )
                unwrapOkOrThrow(res)
                charObj
            }
        })

        charObj.setHidden("stopNotifications", fn("stopNotifications") { _, _ ->
            asyncHostPromise {
                val res = context.sendHostPluginRequest(
                    BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                    BluetoothWebViewFeaturePlugin.CMD_STOP_NOTIFICATIONS,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "deviceId" to BinaryValue.ofString(entry.id),
                            "serviceUuid" to BinaryValue.ofString(svcUuid),
                            "characteristicUuid" to BinaryValue.ofString(charUuid)
                        )
                    )
                )
                unwrapOkOrThrow(res)
                charObj
            }
        })

        val knownDescs = charVal["descriptors"]?.arrayElements.orEmpty()
        charObj.setHidden("getDescriptor", fn("getDescriptor") { _, params ->
            asyncHostPromise {
                val descUuid = requireUuidArg(params.getOrNull(0), "getDescriptor")
                val match = knownDescs.firstOrNull { d ->
                    d["uuid"]?.asString()?.equals(descUuid, ignoreCase = true) == true
                } ?: BinaryValue.ofObject(linkedMapOf("uuid" to BinaryValue.ofString(descUuid)))
                getOrCreateDescriptor(entry, cEntry, match).jsDesc
            }
        })

        charObj.setHidden("getDescriptors", fn("getDescriptors") { _, params ->
            asyncHostPromise {
                val filterUuid = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
                    ?.let { requireUuidArg(it, "getDescriptors") }
                val matching = if (filterUuid.isNullOrBlank()) knownDescs else knownDescs.filter {
                    it["uuid"]?.asString()?.equals(filterUuid, ignoreCase = true) == true
                }
                val arr = Array<BaseObject?>(matching.size) { i ->
                    getOrCreateDescriptor(entry, cEntry, matching[i]).jsDesc
                }
                GenericArray(jsGlobal, jsGlobal.Array, arr)
            }
        })

        return cEntry
    }

    private fun getOrCreateDescriptor(
        entry: DeviceEntry,
        cEntry: CharEntry,
        descVal: BinaryValue
    ): DescEntry {
        val descUuid = descVal["uuid"]?.asString().orEmpty()
        val key = "${cEntry.serviceUuid.lowercase()}|${cEntry.uuid.lowercase()}|${descUuid.lowercase()}"
        entry.descriptorsByKey[key]?.let { return it }

        val descObj = GenericObject(gattDescCtor, jsGlobal)
        val dEntry = DescEntry(
            deviceId = entry.id,
            serviceUuid = cEntry.serviceUuid,
            charUuid = cEntry.uuid,
            uuid = descUuid,
            jsDesc = descObj
        )
        entry.descriptorsByKey[key] = dEntry

        descObj.defineProperty("characteristic", fn("get_characteristic") { _, _ -> cEntry.jsChar }, jsGlobal.NOOP)
        descObj.defineProperty("uuid", fn("get_uuid") { _, _ -> jsGlobal.wrap(descUuid) }, jsGlobal.NOOP)
        descObj.defineProperty("value", fn("get_value") { _, _ -> dEntry.lastValue }, jsGlobal.NOOP)

        descObj.setHidden("readValue", fn("readValue") { _, _ ->
            asyncHostPromise {
                val res = context.sendHostPluginRequest(
                    BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                    BluetoothWebViewFeaturePlugin.CMD_READ_DESC,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "deviceId" to BinaryValue.ofString(entry.id),
                            "serviceUuid" to BinaryValue.ofString(cEntry.serviceUuid),
                            "characteristicUuid" to BinaryValue.ofString(cEntry.uuid),
                            "descriptorUuid" to BinaryValue.ofString(descUuid)
                        )
                    )
                )
                val bytes = unwrapOkOrThrow(res).bytesOrNull() ?: ByteArray(0)
                val dv = createDataViewFromBytes(bytes)
                dEntry.lastValue = dv
                dv
            }
        })

        descObj.setHidden("writeValue", fn("writeValue") { _, params ->
            asyncHostPromise {
                val bytes = extractBufferSource(params.getOrNull(0))
                val res = context.sendHostPluginRequest(
                    BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                    BluetoothWebViewFeaturePlugin.CMD_WRITE_DESC,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "deviceId" to BinaryValue.ofString(entry.id),
                            "serviceUuid" to BinaryValue.ofString(cEntry.serviceUuid),
                            "characteristicUuid" to BinaryValue.ofString(cEntry.uuid),
                            "descriptorUuid" to BinaryValue.ofString(descUuid),
                            "value" to BinaryValue.ofBytes(bytes)
                        )
                    )
                )
                unwrapOkOrThrow(res)
                Undefined
            }
        })

        return dEntry
    }

    private fun buildPropertiesObject(propsVal: BinaryValue?): GenericObject {
        val obj = GenericObject(charPropsCtor, jsGlobal)
        obj.set("broadcast", jsGlobal.wrap(propsVal?.get("broadcast")?.asBoolean(false) == true))
        obj.set("read", jsGlobal.wrap(propsVal?.get("read")?.asBoolean(false) == true))
        obj.set("writeWithoutResponse", jsGlobal.wrap(propsVal?.get("writeWithoutResponse")?.asBoolean(false) == true))
        obj.set("write", jsGlobal.wrap(propsVal?.get("write")?.asBoolean(false) == true))
        obj.set("notify", jsGlobal.wrap(propsVal?.get("notify")?.asBoolean(false) == true))
        obj.set("indicate", jsGlobal.wrap(propsVal?.get("indicate")?.asBoolean(false) == true))
        obj.set("authenticatedSignedWrites", jsGlobal.wrap(propsVal?.get("authenticatedSignedWrites")?.asBoolean(false) == true))
        obj.set("reliableWrite", jsGlobal.wrap(propsVal?.get("reliableWrite")?.asBoolean(false) == true))
        obj.set("writableAuxiliaries", jsGlobal.wrap(propsVal?.get("writableAuxiliaries")?.asBoolean(false) == true))
        return obj
    }

    private fun handleCharacteristicChangedEvent(payload: BinaryValue) {
        val deviceId = payload["deviceId"]?.asString() ?: return
        val svcUuid = payload["serviceUuid"]?.asString()?.lowercase() ?: return
        val charUuid = payload["characteristicUuid"]?.asString()?.lowercase() ?: return
        val bytes = payload["value"]?.bytesOrNull() ?: ByteArray(0)

        val entry = deviceEntries[deviceId] ?: return
        val cEntry = entry.characteristicsByKey["$svcUuid|$charUuid"] ?: return
        cEntry.lastValue = createDataViewFromBytes(bytes)
        context.events.dispatchSimpleEvent(cEntry.jsChar, "characteristicvaluechanged")
    }

    private fun handleDisconnectedEvent(payload: BinaryValue) {
        val deviceId = payload["deviceId"]?.asString() ?: return
        val entry = deviceEntries[deviceId] ?: return
        if (entry.connected) {
            entry.connected = false
            context.events.dispatchSimpleEvent(entry.jsDevice, "gattserverdisconnected")
        }
    }

    private fun parseRequestDeviceOptions(rawOpts: BaseObject?): BinaryValue {
        if (rawOpts == null || rawOpts === Undefined || rawOpts === Null) {
            throwDomError("TypeError", "Failed to execute 'requestDevice' on 'Bluetooth': 1 argument required.")
        }
        val acceptAll = rawOpts.get("acceptAllDevices", Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }?.toBool() == true
        val rawFilters = rawOpts.get("filters", Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }
        val rawOptional = rawOpts.get("optionalServices", Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }

        val filtersList = ArrayList<BinaryValue>()
        if (rawFilters != null) {
            if (rawFilters !is AbstractArray<*> && rawFilters !is GenericArray) {
                throwDomError("TypeError", "'filters' must be an array.")
            }
            val len = rawFilters.get("length", Scopable.OR_NULL)?.toInt() ?: 0
            for (i in 0 until len) {
                val f = (rawFilters as? AbstractArray<*>)?.get(i, Scopable.OR_NULL)
                    ?: rawFilters.get(i.toString(), Scopable.OR_NULL)
                    ?: continue
                if (f === Undefined || f === Null) continue
                val fMap = linkedMapOf<String, BinaryValue>()
                f.get("name", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
                    fMap["name"] = BinaryValue.ofString(it.toString())
                }
                f.get("namePrefix", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
                    fMap["namePrefix"] = BinaryValue.ofString(it.toString())
                }
                val fServices = f.get("services", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                if (fServices != null) {
                    val sLen = fServices.get("length", Scopable.OR_NULL)?.toInt() ?: 0
                    val sList = ArrayList<BinaryValue>(sLen)
                    for (j in 0 until sLen) {
                        val sItem = (fServices as? AbstractArray<*>)?.get(j, Scopable.OR_NULL)
                            ?: fServices.get(j.toString(), Scopable.OR_NULL)
                            ?: continue
                        sList.add(BinaryValue.ofString(requireUuidArg(sItem, "requestDevice")))
                    }
                    fMap["services"] = BinaryValue.ofArray(sList)
                }
                filtersList.add(BinaryValue.ofObject(fMap))
            }
        }

        val optionalList = ArrayList<BinaryValue>()
        if (rawOptional != null) {
            val len = rawOptional.get("length", Scopable.OR_NULL)?.toInt() ?: 0
            for (i in 0 until len) {
                val sItem = (rawOptional as? AbstractArray<*>)?.get(i, Scopable.OR_NULL)
                    ?: rawOptional.get(i.toString(), Scopable.OR_NULL)
                    ?: continue
                optionalList.add(BinaryValue.ofString(requireUuidArg(sItem, "requestDevice")))
            }
        }

        return BinaryValue.ofObject(
            linkedMapOf(
                "acceptAllDevices" to BinaryValue.ofBoolean(acceptAll),
                "filters" to BinaryValue.ofArray(filtersList),
                "optionalServices" to BinaryValue.ofArray(optionalList)
            )
        )
    }

    private fun buildBluetoothUuidHelper(): GenericObject {
        val obj = GenericObject(jsGlobal)
        val canonicalFn = fn("canonicalUUID") { _, params ->
            val raw = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
                ?: throw JSError.JavaException("TypeError", "canonicalUUID requires an integer alias.")
            if (raw !is JSNumber.Instance) {
                throw JSError.JavaException("TypeError", "canonicalUUID requires an integer alias.")
            }
            jsGlobal.wrap(formatNumericUuidAlias(raw.toInt()))
        }
        val resolveUuidFn: (String) -> AbstractFunction = { name ->
            fn(name) { _, params ->
                val raw = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
                    ?: throw JSError.JavaException("TypeError", "$name requires 1 argument.")
                try {
                    jsGlobal.wrap(resolveUuidFromBaseObject(raw, name))
                } catch (t: JSError.Thrown) {
                    throw JSError.JavaException("TypeError", t.what.get("message", Scopable.OR_NULL)?.toString() ?: "Invalid Bluetooth UUID.")
                }
            }
        }
        obj.setHidden("canonicalUUID", canonicalFn)
        obj.setHidden("getService", resolveUuidFn("getService"))
        obj.setHidden("getCharacteristic", resolveUuidFn("getCharacteristic"))
        obj.setHidden("getDescriptor", resolveUuidFn("getDescriptor"))
        return obj
    }

    private fun unwrapOkOrThrow(res: BinaryValue?): BinaryValue {
        if (res == null) {
            throwDomError("NotSupportedError", "Bluetooth host plugin is unavailable.")
        }
        if (res["ok"]?.asBoolean(false) != true) {
            val errName = res["errorName"]?.asString() ?: "NetworkError"
            val msg = res["message"]?.asString() ?: "Bluetooth operation failed."
            throwDomError(errName, msg)
        }
        return res["data"] ?: BinaryValue.Null
    }

    private fun asyncHostPromise(work: () -> BaseObject): JSPromise.Instance {
        val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        val scheduledEpoch = docEpoch
        pendingAsyncOps++
        context.scheduler.queueMicrotask {
            pendingAsyncOps = (pendingAsyncOps - 1).coerceAtLeast(0)
            if (scheduledEpoch != docEpoch) return@queueMicrotask
            try {
                promise.resolve(work())
            } catch (t: Throwable) {
                promise.reject(toJsError(t))
            }
        }
        return promise
    }

    private fun createDataViewFromBytes(bytes: ByteArray): BaseObject {
        val ab = createArrayBufferFromBytes(bytes)
        val dvCtor = jsGlobal.get("DataView", Scopable.OR_NULL) as? BaseFunction
        return dvCtor?.construct(ab) ?: ab
    }

    private fun createArrayBufferFromBytes(bytes: ByteArray): BaseObject {
        val abCtor = jsGlobal.get("ArrayBuffer", Scopable.OR_NULL) as? BaseFunction
        val ab = abCtor?.construct(jsGlobal.wrap(bytes.size.toDouble()))
        if (ab != null) {
            if (ab is ArrayBuffer.Instance) {
                bytes.copyInto(ab.bytes)
                return ab
            }
            val u8 = ab.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
            if (u8?.arrayStorage != null) {
                bytes.copyInto(u8.arrayStorage!!)
                return ab
            }
        }
        return ArrayBuffer.Instance(jsGlobal, jsGlobal.get("ArrayBuffer", Scopable.OR_NULL) as? ArrayBuffer, bytes.copyOf())
    }

    private fun extractBufferSource(arg: BaseObject?): ByteArray {
        if (arg == null || arg === Undefined || arg === Null) {
            throwDomError("TypeError", "BufferSource argument is required.")
        }
        if (arg is ArrayBuffer.Instance) {
            if (arg.isDetached) throwDomError("TypeError", "ArrayBuffer is detached.")
            return arg.bytes.copyOf()
        }
        val polyAb = arg.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
        if (polyAb?.arrayStorage != null) {
            return polyAb.arrayStorage!!.copyOf()
        }
        when (arg) {
            is Uint8Array.Instance -> {
                val len = arg.length()
                val backing = arg.bufferBacking
                if (backing != null) {
                    if (backing.isDetached) throwDomError("TypeError", "Backing ArrayBuffer is detached.")
                    return backing.bytes.copyOfRange(arg.bufferByteOffset, arg.bufferByteOffset + len)
                }
                return arg.arrayStorage?.copyOf(len) ?: ByteArray(len) { i ->
                    (arg.get(i, Scopable.OR_NULL)?.toInt() ?: 0).toByte()
                }
            }
            is Uint16Array.Instance -> {
                val len = arg.length()
                val out = ByteArray(len * 2)
                for (i in 0 until len) {
                    val v = arg.get(i, Scopable.OR_NULL)?.toInt() ?: 0
                    out[i * 2] = (v and 0xFF).toByte()
                    out[i * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
                }
                return out
            }
            is Uint32Array.Instance -> {
                val len = arg.length()
                val out = ByteArray(len * 4)
                for (i in 0 until len) {
                    val v = arg.get(i, Scopable.OR_NULL)?.toDouble()?.toLong() ?: 0L
                    out[i * 4] = (v and 0xFFL).toByte()
                    out[i * 4 + 1] = ((v ushr 8) and 0xFFL).toByte()
                    out[i * 4 + 2] = ((v ushr 16) and 0xFFL).toByte()
                    out[i * 4 + 3] = ((v ushr 24) and 0xFFL).toByte()
                }
                return out
            }
            is Float32Array.Instance -> {
                val len = arg.length()
                val out = ByteArray(len * 4)
                for (i in 0 until len) {
                    val bits = (arg.get(i, Scopable.OR_NULL)?.toFloat() ?: 0f).toRawBits()
                    out[i * 4] = (bits and 0xFF).toByte()
                    out[i * 4 + 1] = ((bits ushr 8) and 0xFF).toByte()
                    out[i * 4 + 2] = ((bits ushr 16) and 0xFF).toByte()
                    out[i * 4 + 3] = ((bits ushr 24) and 0xFF).toByte()
                }
                return out
            }
            is Float64Array.Instance -> {
                val len = arg.length()
                val out = ByteArray(len * 8)
                for (i in 0 until len) {
                    val bits = (arg.get(i, Scopable.OR_NULL)?.toDouble() ?: 0.0).toRawBits()
                    for (b in 0 until 8) {
                        out[i * 8 + b] = ((bits ushr (b * 8)) and 0xFFL).toByte()
                    }
                }
                return out
            }
        }
        val backedBuffer = arg.get("buffer", Scopable.OR_NULL)
        if (backedBuffer != null && backedBuffer !== Undefined && backedBuffer !== Null) {
            val raw = extractBufferSource(backedBuffer)
            val offset = (arg.get("byteOffset", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0)
                .coerceIn(0, raw.size)
            val byteLen = (arg.get("byteLength", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                ?: (raw.size - offset)).coerceIn(0, raw.size - offset)
            return raw.copyOfRange(offset, offset + byteLen)
        }
        throwDomError("TypeError", "Expected ArrayBuffer or ArrayBufferView.")
    }

    private fun formatNumericUuidAlias(alias: Int): String {
        val hex = alias.toLong().and(0xFFFFFFFFL).toString(16).padStart(8, '0')
        return "$hex-0000-1000-8000-00805f9b34fb"
    }

    private fun resolveUuidFromBaseObject(arg: BaseObject, methodName: String): String {
        if (arg is JSNumber.Instance) {
            val d = arg.toDouble()
            if (d.isNaN() || d.isInfinite() || d < 0.0 || d > 4294967295.0 || d != kotlin.math.floor(d)) {
                throwDomError("TypeError", "Failed to execute '$methodName': Invalid numeric Bluetooth UUID.")
            }
            return formatNumericUuidAlias(d.toLong().toInt())
        }
        val s = arg.toString().trim()
        if (s.isEmpty()) {
            throwDomError("TypeError", "Failed to execute '$methodName': UUID must not be blank.")
        }
        return try {
            BluetoothExtension.canonicalUuid(s)
        } catch (e: BluetoothException) {
            throwDomError("TypeError", e.message ?: "Invalid Bluetooth UUID: '$s'.")
        }
    }

    private fun requireUuidArg(arg: BaseObject?, methodName: String): String {
        if (arg == null || arg === Undefined || arg === Null) {
            throwDomError("TypeError", "Failed to execute '$methodName': 1 argument required.")
        }
        return resolveUuidFromBaseObject(arg, methodName)
    }

    private fun illegalCtor(ctorName: String, superProto: BaseObject? = null): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            init {
                if (superProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(superProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun name(): String = ctorName
        }

    private fun createDomException(message: String, name: String): BaseObject {
        if (name == "TypeError") {
            return JSError.Instance(
                jsGlobal.String!!,
                jsGlobal.Error,
                jsGlobal.Symbol.iteratorSymbol,
                jsGlobal.Number!!,
                "TypeError",
                message,
                "TypeError: $message"
            )
        }
        val ctor = jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction
        return ctor?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name))
            ?: JSError.Instance(
                jsGlobal.String!!,
                jsGlobal.Error,
                jsGlobal.Symbol.iteratorSymbol,
                jsGlobal.Number!!,
                name,
                message,
                "$name: $message"
            )
    }

    private fun throwDomError(name: String, message: String): Nothing {
        throw JSError.Thrown(createDomException(message, name))
    }

    private fun toJsError(t: Throwable): BaseObject = when (t) {
        is JSError.Thrown -> t.what
        else -> createDomException(t.message ?: (t::class.simpleName ?: "NetworkError"), "NetworkError")
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
