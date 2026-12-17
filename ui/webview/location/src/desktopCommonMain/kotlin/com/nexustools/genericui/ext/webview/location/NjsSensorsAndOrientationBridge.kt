package com.nexustools.genericui.ext.webview.location

import com.nexustools.knode.location.SensorKind
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined
import kotlinx.coroutines.CancellationException

/**
 * Installs W3C `DeviceOrientationEvent`, `DeviceMotionEvent`, `window.ondeviceorientation*` /
 * `window.ondevicemotion`, `Sensor`, `SensorErrorEvent`, and all 8 W3C Generic Sensor classes
 * (`Accelerometer`, `LinearAccelerationSensor`, `GravitySensor`, `Gyroscope`, `Magnetometer`,
 * `OrientationSensor`, `AbsoluteOrientationSensor`, `RelativeOrientationSensor`,
 * `AmbientLightSensor`) onto an isolated NJS WebView worker runtime.
 */
internal class NjsSensorsAndOrientationBridge(
    private val context: WebViewWorkerPluginContext
) {
    private class SensorInstanceState(
        val kind: SensorKind,
        val jsObject: GenericObject,
        val frequencyHz: Double
    ) {
        var activated: Boolean = false
        var hasReading: Boolean = false
        var timestamp: Double? = null
        var values: DoubleArray = DoubleArray(0)
    }

    private val jsGlobal = context.jsGlobal

    private lateinit var deviceOrientationEventCtor: AbstractFunction
    private lateinit var deviceMotionEventCtor: AbstractFunction
    private lateinit var sensorCtor: AbstractFunction
    private lateinit var sensorErrorEventCtor: AbstractFunction
    private lateinit var accelerometerCtor: AbstractFunction
    private lateinit var linearAccelerationCtor: AbstractFunction
    private lateinit var gravityCtor: AbstractFunction
    private lateinit var gyroscopeCtor: AbstractFunction
    private lateinit var magnetometerCtor: AbstractFunction
    private lateinit var orientationSensorCtor: AbstractFunction
    private lateinit var absoluteOrientationCtor: AbstractFunction
    private lateinit var relativeOrientationCtor: AbstractFunction
    private lateinit var ambientLightCtor: AbstractFunction

    private val stateBySensorObj = LinkedHashMap<BaseObject, SensorInstanceState>()
    private val activeSensors = LinkedHashSet<SensorInstanceState>()

    fun install() {
        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction
        val eventTargetCtor = jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction
        val eventProto = eventCtor?.prototype()
        val eventTargetProto = eventTargetCtor?.prototype()

        installDeviceOrientationAndMotion(eventProto)
        installSensorHierarchy(eventProto, eventTargetProto)

        context.addHostEventListener(LocationWebViewFeaturePlugin.PLUGIN_ID) { eventName, payload ->
            if (payload == null) return@addHostEventListener
            when (eventName) {
                LocationWebViewFeaturePlugin.EVT_DEVICE_ORIENTATION -> dispatchHostOrientation(payload)
                LocationWebViewFeaturePlugin.EVT_DEVICE_MOTION -> dispatchHostMotion(payload)
                LocationWebViewFeaturePlugin.EVT_SENSOR_READING -> handleHostSensorReadingEvent(payload)
                LocationWebViewFeaturePlugin.EVT_SENSOR_ERROR -> handleHostSensorErrorEvent(payload)
            }
        }
    }

    fun hasPendingAsyncWork(): Boolean = activeSensors.isNotEmpty()

    fun resetForNewDocument() {
        val snapshot = activeSensors.toList()
        activeSensors.clear()
        for (state in snapshot) {
            state.activated = false
            state.hasReading = false
            state.timestamp = null
            state.values = DoubleArray(0)
            try {
                context.sendHostPluginRequest(
                    LocationWebViewFeaturePlugin.PLUGIN_ID,
                    LocationWebViewFeaturePlugin.CMD_SENSOR_STOP,
                    BinaryValue.ofObject(linkedMapOf("kind" to BinaryValue.ofString(state.kind.name)))
                )
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                context.consoleLogger("warn", "Failed to stop sensor ${state.kind} on document reset: ${t.message}")
            }
        }
    }

    private fun installDeviceOrientationAndMotion(eventProto: BaseObject?) {
        deviceOrientationEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException(
                    "TypeError",
                    "Failed to construct 'DeviceOrientationEvent': Please use the 'new' operator."
                )

            override fun construct(vararg params: BaseObject): BaseObject {
                if (params.isEmpty() || params[0] === Undefined) {
                    throw JSError.JavaException(
                        "TypeError",
                        "Failed to construct 'DeviceOrientationEvent': 1 argument required, but only 0 present."
                    )
                }
                val type = params[0].toString()
                val initDict = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                return buildDeviceOrientationEvent(this, type, initDict)
            }

            override fun name(): String = "DeviceOrientationEvent"
        }
        deviceOrientationEventCtor.setHidden("requestPermission", fn("requestPermission") { _, _ ->
            requestPermissionPromise()
        })

        deviceMotionEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException(
                    "TypeError",
                    "Failed to construct 'DeviceMotionEvent': Please use the 'new' operator."
                )

            override fun construct(vararg params: BaseObject): BaseObject {
                if (params.isEmpty() || params[0] === Undefined) {
                    throw JSError.JavaException(
                        "TypeError",
                        "Failed to construct 'DeviceMotionEvent': 1 argument required, but only 0 present."
                    )
                }
                val type = params[0].toString()
                val initDict = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                return buildDeviceMotionEvent(this, type, initDict)
            }

            override fun name(): String = "DeviceMotionEvent"
        }
        deviceMotionEventCtor.setHidden("requestPermission", fn("requestPermission") { _, _ ->
            requestPermissionPromise()
        })

        for ((name, ctor) in listOf(
            "DeviceOrientationEvent" to deviceOrientationEventCtor,
            "DeviceMotionEvent" to deviceMotionEventCtor
        )) {
            jsGlobal.setHidden(name, ctor)
            context.windowObj.setHidden(name, ctor)
        }

        context.windowObj.setHidden("ondeviceorientation", Null)
        context.windowObj.setHidden("ondeviceorientationabsolute", Null)
        context.windowObj.setHidden("ondevicemotion", Null)
    }

    private fun installSensorHierarchy(eventProto: BaseObject?, eventTargetProto: BaseObject?) {
        sensorErrorEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'SensorErrorEvent': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                if (params.size < 2 || params[0] === Undefined || params[1] === Undefined || params[1] === Null) {
                    throw JSError.JavaException("TypeError", "Failed to construct 'SensorErrorEvent': 2 arguments required.")
                }
                val type = params[0].toString()
                val initDict = params[1]
                val errorVal = initDict.get("error", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?: throw JSError.JavaException("TypeError", "SensorErrorEventInit.error is required.")
                return buildBaseEventObject(this, type, initDict).apply {
                    set("error", errorVal)
                }
            }

            override fun name(): String = "SensorErrorEvent"
        }

        sensorCtor = illegalCtor("Sensor", eventTargetProto)
        (sensorCtor.prototype() as? GenericObject)?.let { sProto ->
            sProto.setHidden("start", fn("start") { _this, _ ->
                val state = stateBySensorObj[_this]
                    ?: throw JSError.JavaException("TypeError", "Illegal invocation in Sensor.start()")
                startSensorInstance(state)
                Undefined
            })
            sProto.setHidden("stop", fn("stop") { _this, _ ->
                val state = stateBySensorObj[_this]
                    ?: throw JSError.JavaException("TypeError", "Illegal invocation in Sensor.stop()")
                stopSensorInstance(state)
                Undefined
            })
        }

        accelerometerCtor = makeSensorCtor("Accelerometer", SensorKind.ACCELEROMETER, sensorCtor.prototype())
        linearAccelerationCtor = makeSensorCtor("LinearAccelerationSensor", SensorKind.LINEAR_ACCELERATION, accelerometerCtor.prototype())
        gravityCtor = makeSensorCtor("GravitySensor", SensorKind.GRAVITY, accelerometerCtor.prototype())
        gyroscopeCtor = makeSensorCtor("Gyroscope", SensorKind.GYROSCOPE, sensorCtor.prototype())
        magnetometerCtor = makeSensorCtor("Magnetometer", SensorKind.MAGNETOMETER, sensorCtor.prototype())

        orientationSensorCtor = illegalCtor("OrientationSensor", sensorCtor.prototype())
        (orientationSensorCtor.prototype() as? GenericObject)?.let { oriProto ->
            oriProto.setHidden("populateMatrix", fn("populateMatrix") { _this, params ->
                val state = stateBySensorObj[_this]
                    ?: throw JSError.JavaException("TypeError", "Illegal invocation in OrientationSensor.populateMatrix()")
                populateRotationMatrix(state, params.getOrNull(0))
                Undefined
            })
        }
        absoluteOrientationCtor = makeSensorCtor("AbsoluteOrientationSensor", SensorKind.ABSOLUTE_ORIENTATION, orientationSensorCtor.prototype())
        relativeOrientationCtor = makeSensorCtor("RelativeOrientationSensor", SensorKind.RELATIVE_ORIENTATION, orientationSensorCtor.prototype())
        ambientLightCtor = makeSensorCtor("AmbientLightSensor", SensorKind.AMBIENT_LIGHT, sensorCtor.prototype())

        for ((name, ctor) in listOf(
            "Sensor" to sensorCtor,
            "SensorErrorEvent" to sensorErrorEventCtor,
            "Accelerometer" to accelerometerCtor,
            "LinearAccelerationSensor" to linearAccelerationCtor,
            "GravitySensor" to gravityCtor,
            "Gyroscope" to gyroscopeCtor,
            "Magnetometer" to magnetometerCtor,
            "OrientationSensor" to orientationSensorCtor,
            "AbsoluteOrientationSensor" to absoluteOrientationCtor,
            "RelativeOrientationSensor" to relativeOrientationCtor,
            "AmbientLightSensor" to ambientLightCtor
        )) {
            jsGlobal.setHidden(name, ctor)
            context.windowObj.setHidden(name, ctor)
        }
    }

    private fun makeSensorCtor(
        ctorName: String,
        kind: SensorKind,
        parentProto: BaseObject?
    ): AbstractFunction = object : AbstractFunction(jsGlobal) {
        init {
            if (parentProto != null) {
                (prototype() as? GenericObject)?.setPrototypeOf(parentProto)
            }
        }

        override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Failed to construct '$ctorName': Please use the 'new' operator.")

        override fun construct(vararg params: BaseObject): BaseObject {
            val opts = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
            val freq = readPositiveFrequency(opts, ctorName)
            val inst = GenericObject(this, jsGlobal)
            context.events.attachEventTargetMethods(inst, inst)
            val state = SensorInstanceState(kind, inst, freq)
            stateBySensorObj[inst] = state
            attachSensorProperties(inst, state)
            return inst
        }

        override fun name(): String = ctorName
    }

    private fun attachSensorProperties(inst: GenericObject, state: SensorInstanceState) {
        inst.defineProperty("activated", fn("get_activated") { _, _ -> jsGlobal.wrap(state.activated) }, jsGlobal.NOOP)
        inst.defineProperty("hasReading", fn("get_hasReading") { _, _ -> jsGlobal.wrap(state.hasReading) }, jsGlobal.NOOP)
        inst.defineProperty(
            "timestamp",
            fn("get_timestamp") { _, _ -> state.timestamp?.let { jsGlobal.wrap(it) } ?: Null },
            jsGlobal.NOOP
        )
        inst.setHidden("onreading", Null)
        inst.setHidden("onactivate", Null)
        inst.setHidden("onerror", Null)

        when (state.kind) {
            SensorKind.ACCELEROMETER,
            SensorKind.LINEAR_ACCELERATION,
            SensorKind.GRAVITY,
            SensorKind.GYROSCOPE,
            SensorKind.MAGNETOMETER -> {
                inst.defineProperty("x", fn("get_x") { _, _ -> axisVal(state, 0) }, jsGlobal.NOOP)
                inst.defineProperty("y", fn("get_y") { _, _ -> axisVal(state, 1) }, jsGlobal.NOOP)
                inst.defineProperty("z", fn("get_z") { _, _ -> axisVal(state, 2) }, jsGlobal.NOOP)
            }
            SensorKind.ABSOLUTE_ORIENTATION,
            SensorKind.RELATIVE_ORIENTATION -> {
                inst.defineProperty(
                    "quaternion",
                    fn("get_quaternion") { _, _ ->
                        if (!state.hasReading || state.values.size < 4) {
                            Null
                        } else {
                            GenericArray(
                                jsGlobal,
                                jsGlobal.Array,
                                Array<BaseObject?>(4) { idx -> jsGlobal.wrap(state.values[idx]) }
                            )
                        }
                    },
                    jsGlobal.NOOP
                )
            }
            SensorKind.AMBIENT_LIGHT -> {
                inst.defineProperty(
                    "illuminance",
                    fn("get_illuminance") { _, _ -> axisVal(state, 0) },
                    jsGlobal.NOOP
                )
            }
        }
    }

    private fun axisVal(state: SensorInstanceState, index: Int): BaseObject {
        if (!state.hasReading || index >= state.values.size) return Null
        return jsGlobal.wrap(state.values[index])
    }

    private fun startSensorInstance(state: SensorInstanceState) {
        if (state.activated) return
        val res = try {
            context.sendHostPluginRequest(
                LocationWebViewFeaturePlugin.PLUGIN_ID,
                LocationWebViewFeaturePlugin.CMD_SENSOR_START,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "kind" to BinaryValue.ofString(state.kind.name),
                        "frequency" to BinaryValue.ofDouble(state.frequencyHz)
                    )
                )
            )
        } catch (t: Throwable) {
            context.scheduler.queueMicrotask {
                dispatchSensorError(state, "NotReadableError", t.message ?: "Sensor host request failed.")
            }
            return
        }

        if (res == null || res["ok"]?.asBoolean(false) != true) {
            val errName = res?.get("errorName")?.asString() ?: "NotReadableError"
            val msg = res?.get("message")?.asString() ?: "Sensor ${state.kind} is not available."
            state.activated = false
            state.hasReading = false
            context.scheduler.queueMicrotask {
                dispatchSensorError(state, errName, msg)
            }
            return
        }

        state.activated = true
        activeSensors.add(state)

        val initialSample = res["sample"]
        context.scheduler.queueMicrotask {
            if (!state.activated) return@queueMicrotask
            val activateEvt = context.events.createSimpleEvent("activate", bubbles = false, cancelable = false)
            activateEvt.setHidden("isTrusted", jsGlobal.wrap(true))
            context.events.dispatchEventObject(state.jsObject, activateEvt)
            if (initialSample != null && state.activated) {
                applySampleAndDispatchReading(state, initialSample)
            }
        }
    }

    private fun stopSensorInstance(state: SensorInstanceState) {
        if (!state.activated) return
        state.activated = false
        state.hasReading = false
        state.timestamp = null
        state.values = DoubleArray(0)
        activeSensors.remove(state)
        try {
            context.sendHostPluginRequest(
                LocationWebViewFeaturePlugin.PLUGIN_ID,
                LocationWebViewFeaturePlugin.CMD_SENSOR_STOP,
                BinaryValue.ofObject(linkedMapOf("kind" to BinaryValue.ofString(state.kind.name)))
            )
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            context.consoleLogger("warn", "Failed to stop sensor ${state.kind}: ${t.message}")
        }
    }

    internal fun pumpActiveSensors() {
        val current = activeSensors.toList()
        if (current.isEmpty()) return
        for (state in current) {
            if (!state.activated) continue
            val res = try {
                context.sendHostPluginRequest(
                    LocationWebViewFeaturePlugin.PLUGIN_ID,
                    LocationWebViewFeaturePlugin.CMD_SENSOR_READ,
                    BinaryValue.ofObject(linkedMapOf("kind" to BinaryValue.ofString(state.kind.name)))
                )
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                dispatchSensorError(state, "NotReadableError", t.message ?: "Sensor read failed.")
                continue
            } ?: continue

            if (res["ok"]?.asBoolean(false) != true) {
                val errName = res["errorName"]?.asString() ?: "NotReadableError"
                val msg = res["message"]?.asString() ?: "Sensor ${state.kind} became unreadable."
                stopSensorInstance(state)
                dispatchSensorError(state, errName, msg)
                continue
            }
            val sample = res["sample"] ?: continue
            applySampleAndDispatchReading(state, sample)
        }
    }

    private fun handleHostSensorReadingEvent(payload: BinaryValue) {
        val kindName = payload["kind"]?.asString() ?: return
        val sample = payload["sample"] ?: payload
        context.scheduler.queueMicrotask {
            for (state in activeSensors.toList()) {
                if (state.activated && state.kind.name == kindName) {
                    applySampleAndDispatchReading(state, sample)
                }
            }
        }
    }

    private fun handleHostSensorErrorEvent(payload: BinaryValue) {
        val kindName = payload["kind"]?.asString() ?: return
        val errName = payload["errorName"]?.asString() ?: "NotReadableError"
        val msg = payload["message"]?.asString() ?: "Sensor $kindName became unreadable."
        context.scheduler.queueMicrotask {
            for (state in activeSensors.toList()) {
                if (state.activated && state.kind.name == kindName) {
                    stopSensorInstance(state)
                    dispatchSensorError(state, errName, msg)
                }
            }
        }
    }

    private fun applySampleAndDispatchReading(state: SensorInstanceState, sampleVal: BinaryValue) {
        val rawVals = sampleVal["values"]?.arrayElements.orEmpty()
        val arr = DoubleArray(rawVals.size) { idx -> rawVals[idx].asDouble() }
        val ts = sampleVal["timestamp"]?.asDouble() ?: context.scheduler.nowMs()
        val changed = !state.hasReading || !state.values.contentEquals(arr) || state.timestamp != ts
        if (!changed) return
        state.hasReading = true
        state.timestamp = ts
        state.values = arr
        val readingEvt = context.events.createSimpleEvent("reading", bubbles = false, cancelable = false)
        readingEvt.setHidden("isTrusted", jsGlobal.wrap(true))
        context.events.dispatchEventObject(state.jsObject, readingEvt)
    }

    private fun dispatchSensorError(state: SensorInstanceState, errorName: String, message: String) {
        val domEx = createDomException(errorName, message)
        val errEvt = buildBaseEventObject(sensorErrorEventCtor, "error", null).apply {
            set("error", domEx)
            setHidden("isTrusted", jsGlobal.wrap(true))
        }
        context.events.dispatchEventObject(state.jsObject, errEvt)
    }

    private fun populateRotationMatrix(state: SensorInstanceState, target: BaseObject?) {
        if (target == null || target === Undefined || target === Null) {
            throw JSError.JavaException("TypeError", "OrientationSensor.populateMatrix requires a target matrix/buffer.")
        }
        if (!state.hasReading || state.values.size < 4) {
            throw JSError.Thrown(createDomException("NotReadableError", "Sensor has no orientation reading available."))
        }
        val x = state.values[0]
        val y = state.values[1]
        val z = state.values[2]
        val w = state.values[3]
        val m = doubleArrayOf(
            1.0 - 2.0 * y * y - 2.0 * z * z, 2.0 * x * y + 2.0 * z * w, 2.0 * x * z - 2.0 * y * w, 0.0,
            2.0 * x * y - 2.0 * z * w, 1.0 - 2.0 * x * x - 2.0 * z * z, 2.0 * y * z + 2.0 * x * w, 0.0,
            2.0 * x * z + 2.0 * y * w, 2.0 * y * z - 2.0 * x * w, 1.0 - 2.0 * x * x - 2.0 * y * y, 0.0,
            0.0, 0.0, 0.0, 1.0
        )

        val lenObj = target.get("length", Scopable.OR_NULL)
        if (lenObj != null && lenObj !== Undefined && lenObj !== Null) {
            val len = lenObj.toInt()
            if (len < 16) {
                throw JSError.JavaException("TypeError", "Target buffer length ($len) must be at least 16.")
            }
            for (i in 0 until 16) {
                target.set(i, jsGlobal.wrap(m[i]))
            }
            return
        }

        // Support DOMMatrix / DOMMatrixReadOnly m11..m44 properties if passed
        val m11Prop = target.get("m11", Scopable.OR_NULL)
        if (target is GenericObject && m11Prop != null && m11Prop !== Undefined) {
            val keys = arrayOf(
                "m11", "m12", "m13", "m14",
                "m21", "m22", "m23", "m24",
                "m31", "m32", "m33", "m34",
                "m41", "m42", "m43", "m44"
            )
            for (i in 0 until 16) {
                target.set(keys[i], jsGlobal.wrap(m[i]))
            }
            return
        }

        throw JSError.JavaException("TypeError", "Invalid targetBuffer passed to OrientationSensor.populateMatrix().")
    }

    private fun dispatchHostOrientation(payload: BinaryValue) {
        val isAbs = payload["absolute"]?.asBoolean(false) == true
        val type = if (isAbs) "deviceorientationabsolute" else "deviceorientation"
        context.scheduler.queueMicrotask {
            val evt = GenericObject(deviceOrientationEventCtor, jsGlobal)
            populateBaseEventFields(evt, type, bubbles = false, cancelable = false, composed = false)
            evt.set("alpha", payload["alpha"]?.let { jsGlobal.wrap(it.asDouble()) } ?: Null)
            evt.set("beta", payload["beta"]?.let { jsGlobal.wrap(it.asDouble()) } ?: Null)
            evt.set("gamma", payload["gamma"]?.let { jsGlobal.wrap(it.asDouble()) } ?: Null)
            evt.set("absolute", jsGlobal.wrap(isAbs))
            evt.setHidden("isTrusted", jsGlobal.wrap(true))
            context.events.dispatchEventObject(context.windowObj, evt)
        }
    }

    private fun dispatchHostMotion(payload: BinaryValue) {
        context.scheduler.queueMicrotask {
            val evt = GenericObject(deviceMotionEventCtor, jsGlobal)
            populateBaseEventFields(evt, "devicemotion", bubbles = false, cancelable = false, composed = false)
            val accelObj = GenericObject(jsGlobal).apply {
                set("x", payload["accelX"]?.let { jsGlobal.wrap(it.asDouble()) } ?: Null)
                set("y", payload["accelY"]?.let { jsGlobal.wrap(it.asDouble()) } ?: Null)
                set("z", payload["accelZ"]?.let { jsGlobal.wrap(it.asDouble()) } ?: Null)
            }
            val accelGObj = GenericObject(jsGlobal).apply {
                set("x", payload["accelWithGravityX"]?.let { jsGlobal.wrap(it.asDouble()) } ?: Null)
                set("y", payload["accelWithGravityY"]?.let { jsGlobal.wrap(it.asDouble()) } ?: Null)
                set("z", payload["accelWithGravityZ"]?.let { jsGlobal.wrap(it.asDouble()) } ?: Null)
            }
            val rotObj = GenericObject(jsGlobal).apply {
                set("alpha", payload["rotAlpha"]?.let { jsGlobal.wrap(it.asDouble()) } ?: Null)
                set("beta", payload["rotBeta"]?.let { jsGlobal.wrap(it.asDouble()) } ?: Null)
                set("gamma", payload["rotGamma"]?.let { jsGlobal.wrap(it.asDouble()) } ?: Null)
            }
            evt.set("acceleration", accelObj)
            evt.set("accelerationIncludingGravity", accelGObj)
            evt.set("rotationRate", rotObj)
            evt.set("interval", jsGlobal.wrap(payload["interval"]?.asDouble() ?: 16.0))
            evt.setHidden("isTrusted", jsGlobal.wrap(true))
            context.events.dispatchEventObject(context.windowObj, evt)
        }
    }

    private fun buildDeviceOrientationEvent(
        ctor: BaseFunction,
        type: String,
        initDict: BaseObject?
    ): GenericObject = buildBaseEventObject(ctor, type, initDict).apply {
        set("alpha", nullableNumber(initDict, "alpha"))
        set("beta", nullableNumber(initDict, "beta"))
        set("gamma", nullableNumber(initDict, "gamma"))
        set("absolute", jsGlobal.wrap(initDict?.get("absolute", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toBool() ?: false))
    }

    private fun buildDeviceMotionEvent(
        ctor: BaseFunction,
        type: String,
        initDict: BaseObject?
    ): GenericObject = buildBaseEventObject(ctor, type, initDict).apply {
        set("acceleration", initDict?.get("acceleration", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null)
        set(
            "accelerationIncludingGravity",
            initDict?.get("accelerationIncludingGravity", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null
        )
        set("rotationRate", initDict?.get("rotationRate", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null)
        val interval = initDict?.get("interval", Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }?.toDouble()
            ?.takeIf { !it.isNaN() } ?: 0.0
        set("interval", jsGlobal.wrap(interval))
    }

    private fun buildBaseEventObject(
        ctor: BaseFunction,
        type: String,
        initDict: BaseObject?
    ): GenericObject {
        val bubbles = initDict?.get("bubbles", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val cancelable = initDict?.get("cancelable", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val composed = initDict?.get("composed", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val evt = GenericObject(ctor, jsGlobal)
        populateBaseEventFields(evt, type, bubbles, cancelable, composed)
        return evt
    }

    private fun populateBaseEventFields(
        evt: GenericObject,
        type: String,
        bubbles: Boolean,
        cancelable: Boolean,
        composed: Boolean
    ) {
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
    }

    private fun requestPermissionPromise(): JSPromise.Instance {
        val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        val raw = try {
            context.sendHostPluginRequest(
                LocationWebViewFeaturePlugin.PLUGIN_ID,
                LocationWebViewFeaturePlugin.CMD_GEO_PERMISSION,
                BinaryValue.ofObject(linkedMapOf("request" to BinaryValue.ofBoolean(true)))
            )?.asString()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            promise.reject(createDomException("NotAllowedError", t.message ?: "Permission request failed."))
            return promise
        }
        val state = if (raw == "granted") "granted" else "denied"
        promise.resolve(jsGlobal.wrap(state))
        return promise
    }

    private fun nullableNumber(obj: BaseObject?, key: String): BaseObject {
        val raw = obj?.get(key, Scopable.OR_NULL) ?: return Null
        if (raw === Undefined || raw === Null) return Null
        val d = raw.toDouble()
        return if (d.isNaN()) Null else jsGlobal.wrap(d)
    }

    private fun readPositiveFrequency(opts: BaseObject?, ctorName: String): Double {
        if (opts == null) return 60.0
        val raw = opts.get("frequency", Scopable.OR_NULL)
        if (raw == null || raw === Undefined || raw === Null) return 60.0
        val f = raw.toDouble()
        if (f.isNaN() || f.isInfinite() || f <= 0.0) {
            throw JSError.JavaException("TypeError", "Invalid frequency '$f' in $ctorName constructor.")
        }
        return f
    }

    private fun createDomException(name: String, message: String): BaseObject {
        val ctor = jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction
        return ctor?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name)) ?: jsGlobal.wrap("$name: $message")
    }

    private fun illegalCtor(ctorName: String, parentProto: BaseObject? = null): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            init {
                if (parentProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(parentProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun name(): String = ctorName
        }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
