package com.nexustools.genericui.ext.webview.usb

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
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
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint16Array
import com.nexustools.njs.runtime.Uint32Array
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Undefined

/**
 * Installs W3C WebUSB APIs (`navigator.usb`, `USB`, `USBDevice`, `USBConfiguration`,
 * `USBInterface`, `USBAlternateInterface`, `USBEndpoint`, `USBConnectionEvent`,
 * `USBInTransferResult`, `USBOutTransferResult`) onto an isolated desktop WebView NJS worker runtime.
 */
internal class NjsUsbBridge(
    private val context: WebViewWorkerPluginContext
) {
    private val jsGlobal = context.jsGlobal

    private class DeviceEntry(
        val id: String,
        val jsDevice: GenericObject,
        var opened: Boolean = false,
        var configurationObj: BaseObject = Null,
        var configurationsArr: BaseObject = Null
    )

    private lateinit var usbCtor: AbstractFunction
    private lateinit var usbDeviceCtor: AbstractFunction
    private lateinit var usbConfigurationCtor: AbstractFunction
    private lateinit var usbInterfaceCtor: AbstractFunction
    private lateinit var usbAlternateInterfaceCtor: AbstractFunction
    private lateinit var usbEndpointCtor: AbstractFunction
    private lateinit var usbConnectionEventCtor: AbstractFunction
    private lateinit var usbInTransferResultCtor: AbstractFunction
    private lateinit var usbOutTransferResultCtor: AbstractFunction

    private var usbObj: GenericObject? = null
    private val deviceEntries = LinkedHashMap<String, DeviceEntry>()
    private var docEpoch: Int = 0
    private var pendingAsyncOps: Int = 0

    fun install() {
        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()

        usbCtor = illegalCtor("USB", eventTargetProto)
        usbDeviceCtor = illegalCtor("USBDevice")
        usbConfigurationCtor = illegalCtor("USBConfiguration")
        usbInterfaceCtor = illegalCtor("USBInterface")
        usbAlternateInterfaceCtor = illegalCtor("USBAlternateInterface")
        usbEndpointCtor = illegalCtor("USBEndpoint")

        usbConnectionEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventCtor != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventCtor.prototype())
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException(
                    "TypeError",
                    "Failed to construct 'USBConnectionEvent': Please use the 'new' operator."
                )

            override fun construct(vararg params: BaseObject): BaseObject {
                if (params.isEmpty() || params[0] === Undefined) {
                    throw JSError.JavaException(
                        "TypeError",
                        "Failed to construct 'USBConnectionEvent': 1 argument required."
                    )
                }
                val type = params[0].toString()
                val initDict = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val device = initDict?.get("device", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null
                return buildUsbConnectionEvent(type, device, initDict)
            }

            override fun name(): String = "USBConnectionEvent"
        }

        usbInTransferResultCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                val status = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "ok"
                val data = params.getOrNull(1)?.takeIf { it !== Undefined } ?: Null
                return GenericObject(this, jsGlobal).apply {
                    set("status", jsGlobal.wrap(status))
                    set("data", data)
                }
            }

            override fun name(): String = "USBInTransferResult"
        }

        usbOutTransferResultCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                val status = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "ok"
                val bytesWritten = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0
                return GenericObject(this, jsGlobal).apply {
                    set("status", jsGlobal.wrap(status))
                    set("bytesWritten", jsGlobal.wrap(bytesWritten.toDouble()))
                }
            }

            override fun name(): String = "USBOutTransferResult"
        }

        for ((name, value) in listOf(
            "USB" to usbCtor,
            "USBDevice" to usbDeviceCtor,
            "USBConfiguration" to usbConfigurationCtor,
            "USBInterface" to usbInterfaceCtor,
            "USBAlternateInterface" to usbAlternateInterfaceCtor,
            "USBEndpoint" to usbEndpointCtor,
            "USBConnectionEvent" to usbConnectionEventCtor,
            "USBInTransferResult" to usbInTransferResultCtor,
            "USBOutTransferResult" to usbOutTransferResultCtor
        )) {
            jsGlobal.setHidden(name, value)
            context.windowObj.setHidden(name, value)
        }

        val usbInstance = buildNavigatorUsbObject()
        usbObj = usbInstance
        val navObj = context.windowObj.get("navigator", Scopable.OR_NULL) as? GenericObject
        navObj?.defineProperty("usb", fn("get_usb") { _, _ -> usbInstance }, jsGlobal.NOOP)

        context.addHostEventListener(UsbWebViewFeaturePlugin.PLUGIN_ID) { eventName, payload ->
            if (payload == null) return@addHostEventListener
            when (eventName) {
                UsbWebViewFeaturePlugin.EVT_CONNECT,
                UsbWebViewFeaturePlugin.EVT_DISCONNECT -> handleConnectionHostEvent(eventName, payload)
            }
        }
    }

    fun hasPendingAsyncWork(): Boolean = pendingAsyncOps > 0

    fun resetForNewDocument() {
        docEpoch++
        pendingAsyncOps = 0
        deviceEntries.clear()
        usbObj?.setHidden("onconnect", Null)
        usbObj?.setHidden("ondisconnect", Null)
    }

    private fun buildNavigatorUsbObject(): GenericObject {
        val usb = GenericObject(usbCtor, jsGlobal)
        context.events.attachEventTargetMethods(usb, usb)
        usb.setHidden("onconnect", Null)
        usb.setHidden("ondisconnect", Null)

        usb.setHidden("getDevices", fn("getDevices") { _, _ ->
            asyncHostPromise {
                val res = context.sendHostPluginRequest(
                    UsbWebViewFeaturePlugin.PLUGIN_ID,
                    UsbWebViewFeaturePlugin.CMD_GET_DEVICES,
                    null
                )
                val list = unwrapOkOrThrow(res).arrayElements
                val arr = Array<BaseObject?>(list.size) { i -> getOrUpdateDevice(list[i]).jsDevice }
                GenericArray(jsGlobal, jsGlobal.Array, arr)
            }
        })

        usb.setHidden("requestDevice", fn("requestDevice") { _, params ->
            asyncHostPromise {
                val payload = parseRequestDeviceOptions(params.getOrNull(0))
                val res = context.sendHostPluginRequest(
                    UsbWebViewFeaturePlugin.PLUGIN_ID,
                    UsbWebViewFeaturePlugin.CMD_REQUEST_DEVICE,
                    payload
                )
                val devVal = unwrapOkOrThrow(res)
                getOrUpdateDevice(devVal).jsDevice
            }
        })

        return usb
    }

    private fun getOrUpdateDevice(devVal: BinaryValue): DeviceEntry {
        val id = devVal["id"]?.asString().orEmpty()
        val opened = devVal["opened"]?.asBoolean(false) == true
        val cfgVal = devVal["configuration"]?.takeIf { !it.isNull }
        val cfgsList = devVal["configurations"]?.arrayElements.orEmpty()

        val cfgJs = cfgVal?.let(::buildConfigurationObject) ?: Null
        val cfgsJs = GenericArray(
            jsGlobal,
            jsGlobal.Array,
            Array<BaseObject?>(cfgsList.size) { i -> buildConfigurationObject(cfgsList[i]) }
        )

        val existing = deviceEntries[id]
        if (existing != null) {
            existing.opened = opened
            existing.configurationObj = cfgJs
            existing.configurationsArr = cfgsJs
            return existing
        }

        val devObj = GenericObject(usbDeviceCtor, jsGlobal)
        val entry = DeviceEntry(
            id = id,
            jsDevice = devObj,
            opened = opened,
            configurationObj = cfgJs,
            configurationsArr = cfgsJs
        )
        deviceEntries[id] = entry

        devObj.set("vendorId", jsGlobal.wrap((devVal["vendorId"]?.asInt() ?: 0).toDouble()))
        devObj.set("productId", jsGlobal.wrap((devVal["productId"]?.asInt() ?: 0).toDouble()))
        devObj.set("deviceClass", jsGlobal.wrap((devVal["deviceClass"]?.asInt() ?: 0).toDouble()))
        devObj.set("deviceSubclass", jsGlobal.wrap((devVal["deviceSubclass"]?.asInt() ?: 0).toDouble()))
        devObj.set("deviceProtocol", jsGlobal.wrap((devVal["deviceProtocol"]?.asInt() ?: 0).toDouble()))
        devObj.set("deviceVersionMajor", jsGlobal.wrap((devVal["deviceVersionMajor"]?.asInt() ?: 1).toDouble()))
        devObj.set("deviceVersionMinor", jsGlobal.wrap((devVal["deviceVersionMinor"]?.asInt() ?: 0).toDouble()))
        devObj.set("deviceVersionSubminor", jsGlobal.wrap((devVal["deviceVersionSubminor"]?.asInt() ?: 0).toDouble()))
        devObj.set("usbVersionMajor", jsGlobal.wrap((devVal["usbVersionMajor"]?.asInt() ?: 2).toDouble()))
        devObj.set("usbVersionMinor", jsGlobal.wrap((devVal["usbVersionMinor"]?.asInt() ?: 0).toDouble()))
        devObj.set("usbVersionSubminor", jsGlobal.wrap((devVal["usbVersionSubminor"]?.asInt() ?: 0).toDouble()))
        devObj.set("manufacturerName", devVal["manufacturerName"]?.takeIf { !it.isNull }?.asString()?.let(jsGlobal::wrap) ?: Null)
        devObj.set("productName", devVal["productName"]?.takeIf { !it.isNull }?.asString()?.let(jsGlobal::wrap) ?: Null)
        devObj.set("serialNumber", devVal["serialNumber"]?.takeIf { !it.isNull }?.asString()?.let(jsGlobal::wrap) ?: Null)

        devObj.defineProperty("opened", fn("get_opened") { _, _ -> jsGlobal.wrap(entry.opened) }, jsGlobal.NOOP)
        devObj.defineProperty("configuration", fn("get_configuration") { _, _ -> entry.configurationObj }, jsGlobal.NOOP)
        devObj.defineProperty("configurations", fn("get_configurations") { _, _ -> entry.configurationsArr }, jsGlobal.NOOP)

        devObj.setHidden("open", fn("open") { _, _ ->
            asyncHostPromise {
                val res = context.sendHostPluginRequest(
                    UsbWebViewFeaturePlugin.PLUGIN_ID,
                    UsbWebViewFeaturePlugin.CMD_OPEN,
                    BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString(entry.id)))
                )
                getOrUpdateDevice(unwrapOkOrThrow(res))
                Undefined
            }
        })

        devObj.setHidden("close", fn("close") { _, _ ->
            asyncHostPromise {
                val res = context.sendHostPluginRequest(
                    UsbWebViewFeaturePlugin.PLUGIN_ID,
                    UsbWebViewFeaturePlugin.CMD_CLOSE,
                    BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString(entry.id)))
                )
                unwrapOkOrThrow(res)
                entry.opened = false
                Undefined
            }
        })

        devObj.setHidden("forget", fn("forget") { _, _ ->
            asyncHostPromise {
                context.sendHostPluginRequest(
                    UsbWebViewFeaturePlugin.PLUGIN_ID,
                    UsbWebViewFeaturePlugin.CMD_FORGET_DEVICE,
                    BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString(entry.id)))
                )
                deviceEntries.remove(entry.id)
                Undefined
            }
        })

        devObj.setHidden("selectConfiguration", fn("selectConfiguration") { _, params ->
            asyncHostPromise {
                val cfgNum = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: throwDomError("TypeError", "configurationValue is required.")
                val res = context.sendHostPluginRequest(
                    UsbWebViewFeaturePlugin.PLUGIN_ID,
                    UsbWebViewFeaturePlugin.CMD_SELECT_CONFIGURATION,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "deviceId" to BinaryValue.ofString(entry.id),
                            "configurationValue" to BinaryValue.ofInt(cfgNum)
                        )
                    )
                )
                getOrUpdateDevice(unwrapOkOrThrow(res))
                Undefined
            }
        })

        devObj.setHidden("claimInterface", fn("claimInterface") { _, params ->
            asyncHostPromise {
                val ifaceNum = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: throwDomError("TypeError", "interfaceNumber is required.")
                val res = context.sendHostPluginRequest(
                    UsbWebViewFeaturePlugin.PLUGIN_ID,
                    UsbWebViewFeaturePlugin.CMD_CLAIM_INTERFACE,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "deviceId" to BinaryValue.ofString(entry.id),
                            "interfaceNumber" to BinaryValue.ofInt(ifaceNum)
                        )
                    )
                )
                getOrUpdateDevice(unwrapOkOrThrow(res))
                Undefined
            }
        })

        devObj.setHidden("releaseInterface", fn("releaseInterface") { _, params ->
            asyncHostPromise {
                val ifaceNum = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: throwDomError("TypeError", "interfaceNumber is required.")
                val res = context.sendHostPluginRequest(
                    UsbWebViewFeaturePlugin.PLUGIN_ID,
                    UsbWebViewFeaturePlugin.CMD_RELEASE_INTERFACE,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "deviceId" to BinaryValue.ofString(entry.id),
                            "interfaceNumber" to BinaryValue.ofInt(ifaceNum)
                        )
                    )
                )
                getOrUpdateDevice(unwrapOkOrThrow(res))
                Undefined
            }
        })

        devObj.setHidden("selectAlternateInterface", fn("selectAlternateInterface") { _, params ->
            asyncHostPromise {
                val ifaceNum = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: throwDomError("TypeError", "interfaceNumber is required.")
                val altSetting = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: throwDomError("TypeError", "alternateSetting is required.")
                val res = context.sendHostPluginRequest(
                    UsbWebViewFeaturePlugin.PLUGIN_ID,
                    UsbWebViewFeaturePlugin.CMD_SELECT_ALTERNATE,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "deviceId" to BinaryValue.ofString(entry.id),
                            "interfaceNumber" to BinaryValue.ofInt(ifaceNum),
                            "alternateSetting" to BinaryValue.ofInt(altSetting)
                        )
                    )
                )
                getOrUpdateDevice(unwrapOkOrThrow(res))
                Undefined
            }
        })

        devObj.setHidden("controlTransferIn", fn("controlTransferIn") { _, params ->
            asyncHostPromise {
                val setup = parseSetupParams(params.getOrNull(0))
                val length = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: throwDomError("TypeError", "length is required for controlTransferIn.")
                val res = context.sendHostPluginRequest(
                    UsbWebViewFeaturePlugin.PLUGIN_ID,
                    UsbWebViewFeaturePlugin.CMD_CONTROL_TRANSFER_IN,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "deviceId" to BinaryValue.ofString(entry.id),
                            "setup" to setup,
                            "length" to BinaryValue.ofInt(length)
                        )
                    )
                )
                buildInTransferResult(unwrapOkOrThrow(res))
            }
        })

        devObj.setHidden("controlTransferOut", fn("controlTransferOut") { _, params ->
            asyncHostPromise {
                val setup = parseSetupParams(params.getOrNull(0))
                val dataArg = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val bytes = if (dataArg != null) extractBufferSource(dataArg) else null
                val payload = linkedMapOf<String, BinaryValue>(
                    "deviceId" to BinaryValue.ofString(entry.id),
                    "setup" to setup
                )
                if (bytes != null) {
                    payload["data"] = BinaryValue.ofBytes(bytes)
                }
                val res = context.sendHostPluginRequest(
                    UsbWebViewFeaturePlugin.PLUGIN_ID,
                    UsbWebViewFeaturePlugin.CMD_CONTROL_TRANSFER_OUT,
                    BinaryValue.ofObject(payload)
                )
                buildOutTransferResult(unwrapOkOrThrow(res))
            }
        })

        devObj.setHidden("transferIn", fn("transferIn") { _, params ->
            asyncHostPromise {
                val ep = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: throwDomError("TypeError", "endpointNumber is required for transferIn.")
                val length = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: throwDomError("TypeError", "length is required for transferIn.")
                val res = context.sendHostPluginRequest(
                    UsbWebViewFeaturePlugin.PLUGIN_ID,
                    UsbWebViewFeaturePlugin.CMD_TRANSFER_IN,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "deviceId" to BinaryValue.ofString(entry.id),
                            "endpointNumber" to BinaryValue.ofInt(ep),
                            "length" to BinaryValue.ofInt(length)
                        )
                    )
                )
                buildInTransferResult(unwrapOkOrThrow(res))
            }
        })

        devObj.setHidden("transferOut", fn("transferOut") { _, params ->
            asyncHostPromise {
                val ep = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: throwDomError("TypeError", "endpointNumber is required for transferOut.")
                val bytes = extractBufferSource(params.getOrNull(1))
                val res = context.sendHostPluginRequest(
                    UsbWebViewFeaturePlugin.PLUGIN_ID,
                    UsbWebViewFeaturePlugin.CMD_TRANSFER_OUT,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "deviceId" to BinaryValue.ofString(entry.id),
                            "endpointNumber" to BinaryValue.ofInt(ep),
                            "data" to BinaryValue.ofBytes(bytes)
                        )
                    )
                )
                buildOutTransferResult(unwrapOkOrThrow(res))
            }
        })

        devObj.setHidden("clearHalt", fn("clearHalt") { _, params ->
            asyncHostPromise {
                val dir = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?: throwDomError("TypeError", "direction is required for clearHalt.")
                val ep = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                    ?: throwDomError("TypeError", "endpointNumber is required for clearHalt.")
                val res = context.sendHostPluginRequest(
                    UsbWebViewFeaturePlugin.PLUGIN_ID,
                    UsbWebViewFeaturePlugin.CMD_CLEAR_HALT,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "deviceId" to BinaryValue.ofString(entry.id),
                            "direction" to BinaryValue.ofString(dir),
                            "endpointNumber" to BinaryValue.ofInt(ep)
                        )
                    )
                )
                unwrapOkOrThrow(res)
                Undefined
            }
        })

        devObj.setHidden("reset", fn("reset") { _, _ ->
            asyncHostPromise {
                val res = context.sendHostPluginRequest(
                    UsbWebViewFeaturePlugin.PLUGIN_ID,
                    UsbWebViewFeaturePlugin.CMD_RESET,
                    BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString(entry.id)))
                )
                unwrapOkOrThrow(res)
                Undefined
            }
        })

        return entry
    }

    private fun buildConfigurationObject(cfgVal: BinaryValue): GenericObject {
        val ifaces = cfgVal["interfaces"]?.arrayElements.orEmpty()
        val ifacesArr = GenericArray(
            jsGlobal,
            jsGlobal.Array,
            Array<BaseObject?>(ifaces.size) { i -> buildInterfaceObject(ifaces[i]) }
        )
        return GenericObject(usbConfigurationCtor, jsGlobal).apply {
            set("configurationValue", jsGlobal.wrap((cfgVal["configurationValue"]?.asInt() ?: 1).toDouble()))
            set("configurationName", cfgVal["configurationName"]?.takeIf { !it.isNull }?.asString()?.let(jsGlobal::wrap) ?: Null)
            set("interfaces", ifacesArr)
        }
    }

    private fun buildInterfaceObject(ifaceVal: BinaryValue): GenericObject {
        val altObj = ifaceVal["alternate"]?.let(::buildAlternateObject) ?: Null
        val alts = ifaceVal["alternates"]?.arrayElements.orEmpty()
        val altsArr = GenericArray(
            jsGlobal,
            jsGlobal.Array,
            Array<BaseObject?>(alts.size) { i -> buildAlternateObject(alts[i]) }
        )
        return GenericObject(usbInterfaceCtor, jsGlobal).apply {
            set("interfaceNumber", jsGlobal.wrap((ifaceVal["interfaceNumber"]?.asInt() ?: 0).toDouble()))
            set("alternate", altObj)
            set("alternates", altsArr)
            set("claimed", jsGlobal.wrap(ifaceVal["claimed"]?.asBoolean(false) == true))
        }
    }

    private fun buildAlternateObject(altVal: BinaryValue): GenericObject {
        val eps = altVal["endpoints"]?.arrayElements.orEmpty()
        val epsArr = GenericArray(
            jsGlobal,
            jsGlobal.Array,
            Array<BaseObject?>(eps.size) { i -> buildEndpointObject(eps[i]) }
        )
        return GenericObject(usbAlternateInterfaceCtor, jsGlobal).apply {
            set("alternateSetting", jsGlobal.wrap((altVal["alternateSetting"]?.asInt() ?: 0).toDouble()))
            set("interfaceClass", jsGlobal.wrap((altVal["interfaceClass"]?.asInt() ?: 0).toDouble()))
            set("interfaceSubclass", jsGlobal.wrap((altVal["interfaceSubclass"]?.asInt() ?: 0).toDouble()))
            set("interfaceProtocol", jsGlobal.wrap((altVal["interfaceProtocol"]?.asInt() ?: 0).toDouble()))
            set("interfaceName", altVal["interfaceName"]?.takeIf { !it.isNull }?.asString()?.let(jsGlobal::wrap) ?: Null)
            set("endpoints", epsArr)
        }
    }

    private fun buildEndpointObject(epVal: BinaryValue): GenericObject =
        GenericObject(usbEndpointCtor, jsGlobal).apply {
            set("endpointNumber", jsGlobal.wrap((epVal["endpointNumber"]?.asInt() ?: 0).toDouble()))
            set("direction", jsGlobal.wrap(epVal["direction"]?.asString() ?: "in"))
            set("type", jsGlobal.wrap(epVal["type"]?.asString() ?: "bulk"))
            set("packetSize", jsGlobal.wrap((epVal["packetSize"]?.asInt() ?: 64).toDouble()))
        }

    private fun buildInTransferResult(resVal: BinaryValue): GenericObject {
        val status = resVal["status"]?.asString() ?: "ok"
        val bytes = resVal["data"]?.bytesOrNull()
        val dv = if (bytes != null) createDataViewFromBytes(bytes) else Null
        return usbInTransferResultCtor.construct(jsGlobal.wrap(status), dv) as GenericObject
    }

    private fun buildOutTransferResult(resVal: BinaryValue): GenericObject {
        val status = resVal["status"]?.asString() ?: "ok"
        val written = resVal["bytesWritten"]?.asInt() ?: 0
        return usbOutTransferResultCtor.construct(jsGlobal.wrap(status), jsGlobal.wrap(written.toDouble())) as GenericObject
    }

    private fun handleConnectionHostEvent(eventName: String, payload: BinaryValue) {
        val targetUsb = usbObj ?: return
        val entry = getOrUpdateDevice(payload)
        if (eventName == UsbWebViewFeaturePlugin.EVT_DISCONNECT) {
            entry.opened = false
        }
        val evt = buildUsbConnectionEvent(eventName, entry.jsDevice, null)
        evt.setHidden("isTrusted", jsGlobal.wrap(true))
        context.events.dispatchEventObject(targetUsb, evt)
    }

    private fun buildUsbConnectionEvent(
        type: String,
        deviceObj: BaseObject,
        initDict: BaseObject?
    ): GenericObject {
        val bubbles = initDict?.get("bubbles", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val cancelable = initDict?.get("cancelable", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val composed = initDict?.get("composed", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val evt = GenericObject(usbConnectionEventCtor, jsGlobal)
        evt.set("type", jsGlobal.wrap(type))
        evt.set("bubbles", jsGlobal.wrap(bubbles))
        evt.set("cancelable", jsGlobal.wrap(cancelable))
        evt.set("composed", jsGlobal.wrap(composed))
        evt.set("defaultPrevented", jsGlobal.wrap(false))
        evt.set("eventPhase", jsGlobal.wrap(0.0))
        evt.set("target", Null)
        evt.set("currentTarget", Null)
        evt.set("timeStamp", jsGlobal.wrap(context.scheduler.nowMs()))
        evt.set("isTrusted", jsGlobal.wrap(false))
        evt.set("device", deviceObj)
        evt.setHidden("__stopProp", jsGlobal.wrap(false))
        evt.setHidden("__stopImm", jsGlobal.wrap(false))
        evt.setHidden("__inPassive", jsGlobal.wrap(false))
        evt.setHidden("preventDefault", fn("preventDefault") { _this, _ ->
            if (_this.get("cancelable").toBool() && !_this.get("__inPassive").toBool()) {
                (_this as? GenericObject)?.setHidden("defaultPrevented", jsGlobal.wrap(true))
            }
            Undefined
        })
        evt.setHidden("stopPropagation", fn("stopPropagation") { _this, _ ->
            (_this as? GenericObject)?.setHidden("__stopProp", jsGlobal.wrap(true))
            Undefined
        })
        evt.setHidden("stopImmediatePropagation", fn("stopImmediatePropagation") { _this, _ ->
            (_this as? GenericObject)?.setHidden("__stopProp", jsGlobal.wrap(true))
            (_this as? GenericObject)?.setHidden("__stopImm", jsGlobal.wrap(true))
            Undefined
        })
        return evt
    }

    private fun parseRequestDeviceOptions(rawOpts: BaseObject?): BinaryValue {
        if (rawOpts == null || rawOpts === Undefined || rawOpts === Null) {
            throwDomError("TypeError", "Failed to execute 'requestDevice' on 'USB': 1 argument required.")
        }
        val rawFilters = rawOpts.get("filters", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
            ?: throwDomError("TypeError", "Failed to execute 'requestDevice' on 'USB': 'filters' is required.")
        if (rawFilters !is AbstractArray<*> && rawFilters !is GenericArray) {
            throwDomError("TypeError", "Failed to execute 'requestDevice' on 'USB': 'filters' must be an array.")
        }
        val len = rawFilters.get("length", Scopable.OR_NULL)?.toInt() ?: 0
        val filtersList = ArrayList<BinaryValue>(len)
        for (i in 0 until len) {
            val f = (rawFilters as? AbstractArray<*>)?.get(i, Scopable.OR_NULL)
                ?: rawFilters.get(i.toString(), Scopable.OR_NULL)
                ?: continue
            if (f === Undefined || f === Null) continue
            val fMap = linkedMapOf<String, BinaryValue>()
            f.get("vendorId", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
                fMap["vendorId"] = BinaryValue.ofInt(it.toInt())
            }
            f.get("productId", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
                fMap["productId"] = BinaryValue.ofInt(it.toInt())
            }
            f.get("classCode", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
                fMap["classCode"] = BinaryValue.ofInt(it.toInt())
            }
            f.get("subclassCode", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
                fMap["subclassCode"] = BinaryValue.ofInt(it.toInt())
            }
            f.get("protocolCode", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
                fMap["protocolCode"] = BinaryValue.ofInt(it.toInt())
            }
            f.get("serialNumber", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
                fMap["serialNumber"] = BinaryValue.ofString(it.toString())
            }
            filtersList.add(BinaryValue.ofObject(fMap))
        }
        return BinaryValue.ofObject(linkedMapOf("filters" to BinaryValue.ofArray(filtersList)))
    }

    private fun parseSetupParams(rawSetup: BaseObject?): BinaryValue {
        if (rawSetup == null || rawSetup === Undefined || rawSetup === Null) {
            throwDomError("TypeError", "USBControlTransferParameters object is required.")
        }
        val requestType = rawSetup.get("requestType", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
            ?: throwDomError("TypeError", "setup.requestType is required.")
        val recipient = rawSetup.get("recipient", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
            ?: throwDomError("TypeError", "setup.recipient is required.")
        val request = rawSetup.get("request", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
            ?: throwDomError("TypeError", "setup.request is required.")
        val value = rawSetup.get("value", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
            ?: throwDomError("TypeError", "setup.value is required.")
        val index = rawSetup.get("index", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
            ?: throwDomError("TypeError", "setup.index is required.")
        return BinaryValue.ofObject(
            linkedMapOf(
                "requestType" to BinaryValue.ofString(requestType),
                "recipient" to BinaryValue.ofString(recipient),
                "request" to BinaryValue.ofInt(request),
                "value" to BinaryValue.ofInt(value),
                "index" to BinaryValue.ofInt(index)
            )
        )
    }

    private fun unwrapOkOrThrow(res: BinaryValue?): BinaryValue {
        if (res == null) {
            throwDomError("NotSupportedError", "USB host plugin is unavailable.")
        }
        if (res["ok"]?.asBoolean(false) != true) {
            val errName = res["errorName"]?.asString() ?: "NetworkError"
            val msg = res["message"]?.asString() ?: "USB operation failed."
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
