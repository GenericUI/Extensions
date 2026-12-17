package com.nexustools.genericui.ext.notifications.webview

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSBoolean
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSNumber
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined
import kotlinx.coroutines.CancellationException

/**
 * Installs the W3C `window.Notification` API onto an NJS WebView worker runtime, delegating
 * permission checks, notification display, dismissal, and interaction events to the host process
 * via [WebViewWorkerPluginContext].
 */
internal class NjsNotificationBridge(
    private val context: WebViewWorkerPluginContext
) {
    private val jsGlobal = context.jsGlobal

    private data class ListenerEntry(
        val type: String,
        val callback: BaseFunction,
        val capture: Boolean,
        val once: Boolean
    )

    private class NotificationInstanceState(
        val id: String,
        val jsObj: GenericObject,
        val tag: String,
        var closed: Boolean = false
    )

    private var nextIdCounter: Long = 1L
    private val instancesById = LinkedHashMap<String, NotificationInstanceState>()
    private val stateByJsObj = LinkedHashMap<BaseObject, NotificationInstanceState>()
    private val instancesByTag = LinkedHashMap<String, NotificationInstanceState>()
    private val listenersByTarget = LinkedHashMap<BaseObject, MutableList<ListenerEntry>>()

    fun install() {
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()

        val notifCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                throw JSError.JavaException(
                    "TypeError",
                    "Failed to construct 'Notification': Please use the 'new' operator, this DOM object constructor cannot be called as a function."
                )
            }

            override fun construct(vararg params: BaseObject): BaseObject {
                if (params.isEmpty() || params[0] === Undefined) {
                    throw JSError.JavaException(
                        "TypeError",
                        "Failed to construct 'Notification': 1 argument required, but only 0 present."
                    )
                }
                val title = params[0].toString()
                val optionsObj = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                return createNotificationInstance(this, title, optionsObj)
            }

            override fun name(): String = "Notification"
        }

        val proto = notifCtor.prototype() as? GenericObject
        if (proto != null) {
            attachEventTargetMethods(proto)
            proto.setHidden("close", fn("close") { _this, _ ->
                stateByJsObj[_this]?.let { closeNotificationInstance(it, emitHostClose = true) }
                Undefined
            })
        }

        notifCtor.defineProperty("permission", fn("get_permission") { _, _ ->
            jsGlobal.wrap(queryHostPermission())
        }, jsGlobal.NOOP)
        notifCtor.setHidden("maxActions", jsGlobal.wrap(MAX_ACTIONS.toDouble()))
        notifCtor.setHidden("requestPermission", fn("requestPermission") { _, params ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val resolved = context.sendHostPluginRequest(
                pluginId = NotificationsWebViewFeaturePlugin.PLUGIN_ID,
                command = NotificationsWebViewFeaturePlugin.CMD_REQUEST_PERMISSION,
                payload = null
            )?.asString()?.takeIf { it.isNotBlank() } ?: "denied"
            val jsPerm = jsGlobal.wrap(resolved)
            promise.resolve(jsPerm)
            val deprecatedCb = params.getOrNull(0) as? BaseFunction
            if (deprecatedCb != null) {
                context.scheduler.queueMicrotask {
                    context.scheduler.invokeJsCallbackSafely(deprecatedCb, Undefined, jsPerm)
                }
            }
            promise
        })

        jsGlobal.setHidden("Notification", notifCtor)

        context.addHostEventListener(NotificationsWebViewFeaturePlugin.PLUGIN_ID) { eventName, payload ->
            val id = payload?.get("id")?.asString()?.takeIf { it.isNotBlank() } ?: return@addHostEventListener
            val state = instancesById[id] ?: return@addHostEventListener
            when (eventName) {
                NotificationsWebViewFeaturePlugin.EVT_CLICK -> {
                    if (!state.closed) {
                        val action = payload["action"]?.asString()
                        dispatchNotificationEvent(state, "click") { evt ->
                            if (action != null) {
                                evt.set("action", jsGlobal.wrap(action))
                            }
                        }
                    }
                }
                NotificationsWebViewFeaturePlugin.EVT_CLOSE -> {
                    closeNotificationInstance(state, emitHostClose = false)
                }
            }
        }
    }

    private fun queryHostPermission(): String =
        context.sendHostPluginRequest(
            pluginId = NotificationsWebViewFeaturePlugin.PLUGIN_ID,
            command = NotificationsWebViewFeaturePlugin.CMD_PERMISSION,
            payload = null
        )?.asString()?.takeIf { it.isNotBlank() } ?: "default"

    private fun createNotificationInstance(
        ctor: BaseFunction,
        title: String,
        options: BaseObject?
    ): GenericObject {
        val body = readStringOption(options, "body", "")
        val rawDir = readStringOption(options, "dir", "auto")
        val dir = if (rawDir == "auto" || rawDir == "ltr" || rawDir == "rtl") rawDir else "auto"
        val lang = readStringOption(options, "lang", "")
        val tag = readStringOption(options, "tag", "")
        val icon = readStringOption(options, "icon", "")
        val badge = readStringOption(options, "badge", "")
        val silent = readBooleanOption(options, "silent", false)
        val requireInteraction = readBooleanOption(options, "requireInteraction", false)
        val renotify = readBooleanOption(options, "renotify", false)
        val timestamp = readTimestampOption(options)
        val dataObj = options?.get("data", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null

        val actionsResult = parseActionsOption(options)
        val actionsJsArray = actionsResult.first
        val actionsBinary = actionsResult.second

        val id = "webview-notif-${nextIdCounter++}"
        val inst = GenericObject(ctor, jsGlobal)
        inst.set("title", jsGlobal.wrap(title))
        inst.set("body", jsGlobal.wrap(body))
        inst.set("dir", jsGlobal.wrap(dir))
        inst.set("lang", jsGlobal.wrap(lang))
        inst.set("tag", jsGlobal.wrap(tag))
        inst.set("icon", jsGlobal.wrap(icon))
        inst.set("badge", jsGlobal.wrap(badge))
        inst.set("silent", jsGlobal.wrap(silent))
        inst.set("requireInteraction", jsGlobal.wrap(requireInteraction))
        inst.set("renotify", jsGlobal.wrap(renotify))
        inst.set("timestamp", jsGlobal.wrap(timestamp.toDouble()))
        inst.set("data", dataObj)
        inst.set("actions", actionsJsArray)
        inst.set("onclick", Null)
        inst.set("onshow", Null)
        inst.set("onerror", Null)
        inst.set("onclose", Null)

        val state = NotificationInstanceState(id = id, jsObj = inst, tag = tag)
        if (tag.isNotEmpty()) {
            val prev = instancesByTag[tag]
            if (prev != null && !prev.closed) {
                closeNotificationInstance(prev, emitHostClose = false)
            }
            instancesByTag[tag] = state
        }
        instancesById[id] = state
        stateByJsObj[inst] = state

        val payloadFields = linkedMapOf<String, BinaryValue>(
            "id" to BinaryValue.ofString(id),
            "title" to BinaryValue.ofString(title),
            "body" to BinaryValue.ofString(body),
            "dir" to BinaryValue.ofString(dir),
            "lang" to BinaryValue.ofString(lang),
            "tag" to BinaryValue.ofString(tag),
            "icon" to BinaryValue.ofString(icon),
            "badge" to BinaryValue.ofString(badge),
            "silent" to BinaryValue.ofBoolean(silent),
            "requireInteraction" to BinaryValue.ofBoolean(requireInteraction),
            "renotify" to BinaryValue.ofBoolean(renotify),
            "timestamp" to BinaryValue.ofLong(timestamp),
            "actions" to BinaryValue.ofArray(actionsBinary)
        )
        encodeDataPayload(dataObj)?.let { payloadFields["data"] = it }

        val reply = try {
            context.sendHostPluginRequest(
                pluginId = NotificationsWebViewFeaturePlugin.PLUGIN_ID,
                command = NotificationsWebViewFeaturePlugin.CMD_SHOW,
                payload = BinaryValue.ofObject(payloadFields)
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Error) {
            throw err
        } catch (_: Exception) {
            null
        }

        val ok = reply?.get("ok")?.asBoolean(false) == true
        if (ok) {
            context.scheduler.queueMicrotask {
                if (!state.closed) {
                    dispatchNotificationEvent(state, "show")
                }
            }
        } else {
            instancesById.remove(id)
            if (tag.isNotEmpty() && instancesByTag[tag] === state) {
                instancesByTag.remove(tag)
            }
            state.closed = true
            context.scheduler.queueMicrotask {
                dispatchNotificationEvent(state, "error")
            }
        }
        return inst
    }

    private fun closeNotificationInstance(
        state: NotificationInstanceState,
        emitHostClose: Boolean
    ) {
        if (state.closed) return
        state.closed = true
        instancesById.remove(state.id)
        if (state.tag.isNotEmpty() && instancesByTag[state.tag] === state) {
            instancesByTag.remove(state.tag)
        }
        if (emitHostClose) {
            try {
                context.sendHostPluginRequest(
                    pluginId = NotificationsWebViewFeaturePlugin.PLUGIN_ID,
                    command = NotificationsWebViewFeaturePlugin.CMD_CLOSE,
                    payload = BinaryValue.ofObject(mapOf("id" to BinaryValue.ofString(state.id)))
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Error) {
                throw err
            } catch (_: Exception) {
                // Best-effort host dismissal when closing WebView notification handle.
            }
        }
        dispatchNotificationEvent(state, "close")
    }

    private fun dispatchNotificationEvent(
        state: NotificationInstanceState,
        type: String,
        extraProps: ((GenericObject) -> Unit)? = null
    ): Boolean {
        val evtCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction
        val evt = (evtCtor?.construct(jsGlobal.wrap(type)) as? GenericObject) ?: GenericObject(jsGlobal).apply {
            set("type", jsGlobal.wrap(type))
            set("bubbles", jsGlobal.wrap(false))
            set("cancelable", jsGlobal.wrap(false))
            set("defaultPrevented", jsGlobal.wrap(false))
        }
        evt.setHidden("target", state.jsObj)
        evt.setHidden("currentTarget", state.jsObj)
        evt.setHidden("isTrusted", jsGlobal.wrap(true))
        extraProps?.invoke(evt)
        return dispatchOnTarget(state.jsObj, evt)
    }

    private fun dispatchOnTarget(target: BaseObject, eventObj: GenericObject): Boolean {
        val type = eventObj.get("type", Scopable.OR_NULL)?.toString().orEmpty()
        eventObj.setHidden("target", target)
        eventObj.setHidden("currentTarget", target)
        eventObj.setHidden("eventPhase", jsGlobal.wrap(2.0))

        val entries = listenersByTarget[target]?.toList().orEmpty()
        for (entry in entries) {
            if (eventObj.get("__stopImm", Scopable.OR_NULL)?.toBool() == true) break
            if (entry.type != type) continue
            if (entry.once) {
                listenersByTarget[target]?.remove(entry)
            }
            context.scheduler.invokeJsCallbackSafely(entry.callback, target, eventObj)
        }

        val idlHandler = target.get("on$type", Scopable.OR_NULL) as? BaseFunction
        if (idlHandler != null && eventObj.get("__stopImm", Scopable.OR_NULL)?.toBool() != true) {
            context.scheduler.invokeJsCallbackSafely(idlHandler, target, eventObj)
        }
        eventObj.setHidden("eventPhase", jsGlobal.wrap(0.0))
        eventObj.setHidden("currentTarget", Null)
        return !(eventObj.get("cancelable", Scopable.OR_NULL)?.toBool() == true &&
            eventObj.get("defaultPrevented", Scopable.OR_NULL)?.toBool() == true)
    }

    private fun attachEventTargetMethods(proto: GenericObject) {
        proto.setHidden("addEventListener", fn("addEventListener") { _this, params ->
            val type = params.getOrNull(0)?.toString().orEmpty()
            val cb = params.getOrNull(1) as? BaseFunction ?: return@fn Undefined
            val opts = params.getOrNull(2)
            var capture = false
            var once = false
            var signal: BaseObject? = null
            if (opts != null && opts !== Undefined && opts !== Null) {
                val isDict = opts is GenericObject &&
                    opts !is JSBoolean.Instance &&
                    opts !is JSNumber.Instance &&
                    opts !is JSString.Instance
                if (isDict) {
                    capture = opts.get("capture", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
                    once = opts.get("once", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
                    signal = opts.get("signal", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                } else {
                    capture = opts.toBool()
                }
            }
            if (signal != null && signal.get("aborted", Scopable.OR_NULL)?.toBool() == true) {
                return@fn Undefined
            }
            val list = listenersByTarget.getOrPut(_this) { ArrayList() }
            if (list.none { it.type == type && it.callback === cb && it.capture == capture }) {
                val entry = ListenerEntry(type, cb, capture, once)
                list.add(entry)
                if (signal != null) {
                    val sigAdd = signal.get("addEventListener", Scopable.OR_NULL) as? BaseFunction
                    sigAdd?.call(signal, jsGlobal.wrap("abort"), fn("removeOnAbort") { _, _ ->
                        listenersByTarget[_this]?.remove(entry)
                        Undefined
                    })
                }
            }
            Undefined
        })

        proto.setHidden("removeEventListener", fn("removeEventListener") { _this, params ->
            val type = params.getOrNull(0)?.toString().orEmpty()
            val cb = params.getOrNull(1) as? BaseFunction ?: return@fn Undefined
            val opts = params.getOrNull(2)
            val isDict = opts is GenericObject &&
                opts !is JSBoolean.Instance &&
                opts !is JSNumber.Instance &&
                opts !is JSString.Instance
            val capture = when {
                isDict -> opts.get("capture", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
                opts != null && opts !== Undefined && opts !== Null -> opts.toBool()
                else -> false
            }
            listenersByTarget[_this]?.removeAll { it.type == type && it.callback === cb && it.capture == capture }
            Undefined
        })

        proto.setHidden("dispatchEvent", fn("dispatchEvent") { _this, params ->
            val evt = params.getOrNull(0) as? GenericObject ?: return@fn jsGlobal.wrap(false)
            jsGlobal.wrap(dispatchOnTarget(_this, evt))
        })
    }

    private fun readStringOption(options: BaseObject?, key: String, fallback: String): String {
        val raw = options?.get(key, Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } ?: return fallback
        return raw.toString()
    }

    private fun readBooleanOption(options: BaseObject?, key: String, fallback: Boolean): Boolean {
        val raw = options?.get(key, Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } ?: return fallback
        return raw.toBool()
    }

    private fun readTimestampOption(options: BaseObject?): Long {
        val raw = options?.get("timestamp", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
        if (raw != null) {
            val d = raw.toDouble()
            if (!d.isNaN()) return d.toLong()
        }
        val dateObj = jsGlobal.get("Date", Scopable.OR_NULL) as? GenericObject
        val nowFn = dateObj?.get("now", Scopable.OR_NULL) as? BaseFunction
        val nowVal = nowFn?.call(dateObj)?.toDouble()
        return if (nowVal != null && !nowVal.isNaN()) nowVal.toLong() else 0L
    }

    private fun parseActionsOption(options: BaseObject?): Pair<GenericArray, List<BinaryValue>> {
        val raw = options?.get("actions", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
        val jsItems = ArrayList<BaseObject?>()
        val binItems = ArrayList<BinaryValue>()
        if (raw is AbstractArray<*>) {
            val len = raw.length().coerceAtMost(MAX_ACTIONS)
            for (i in 0 until len) {
                val item = raw.get(i, Scopable.OR_NULL) ?: continue
                val actionId = item.get("action", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val title = item.get("title", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val icon = item.get("icon", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val normalizedObj = GenericObject(jsGlobal).apply {
                    set("action", jsGlobal.wrap(actionId))
                    set("title", jsGlobal.wrap(title))
                    set("icon", jsGlobal.wrap(icon))
                }
                jsItems.add(normalizedObj)
                binItems.add(
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "action" to BinaryValue.ofString(actionId),
                            "title" to BinaryValue.ofString(title),
                            "icon" to BinaryValue.ofString(icon)
                        )
                    )
                )
            }
        }
        val jsArr = GenericArray(jsGlobal, jsGlobal.Array, jsItems.toTypedArray())
        return jsArr to binItems
    }

    private fun encodeDataPayload(dataObj: BaseObject): BinaryValue? {
        if (dataObj === Null || dataObj === Undefined) return null
        if (dataObj !is GenericObject || dataObj is JSString.Instance || dataObj is JSNumber.Instance || dataObj is JSBoolean.Instance) {
            return BinaryValue.ofObject(mapOf("value" to BinaryValue.ofString(dataObj.toString())))
        }
        val entries = LinkedHashMap<String, BinaryValue>()
        for (key in dataObj.keys()) {
            val v = dataObj.get(key, Scopable.OR_NULL)
            if (v !== Undefined && v !== Null && v !is BaseFunction) {
                entries[key] = BinaryValue.ofString(v.toString())
            }
        }
        return if (entries.isEmpty()) null else BinaryValue.ofObject(entries)
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }

    private companion object {
        const val MAX_ACTIONS: Int = 4
    }
}
