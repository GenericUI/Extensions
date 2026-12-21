package com.nexustools.genericui.ext.webview.desktop.devtools

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomNodeRegistry
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSBoolean
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSNumber
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.floor
import kotlin.time.TimeSource

/**
 * Implements CDP `Runtime.*` commands (`enable`, `evaluate`, `clearConsole`) with `$0`, `$()`,
 * `$$()` helper injection, console log history retention, and `consoleAPICalled` /
 * `exceptionThrown` event forwarding.
 */
internal class DevToolsRuntimeDomain(
    private val jsGlobal: Global,
    private val nodeRegistry: DevToolsNodeRegistry,
    private val domNodeRegistry: NjsDomNodeRegistry,
    private val preprocessAndCompileEval: (expression: String) -> BaseObject,
    private val pumpAfterEval: () -> Unit,
    private val emitEvent: (method: String, params: BinaryValue) -> Unit
) {
    companion object {
        private const val MAX_CONSOLE_ENTRIES: Int = 500
    }

    var enabled: Boolean = false
        private set

    private val startMark = TimeSource.Monotonic.markNow()
    private val consoleBuffer = ArrayList<BinaryValue>()
    private val exceptionBuffer = ArrayList<BinaryValue>()

    fun handle(method: String, params: BinaryValue, selectedElement: WebDomElement?): BinaryValue = when (method) {
        "Runtime.enable" -> {
            enabled = true
            val bufferedExceptions = exceptionBuffer.toList()
            for (ex in bufferedExceptions) {
                emitEvent("Runtime.exceptionThrown", ex)
            }
            BinaryValue.ofObject(
                mapOf(
                    "bufferedCount" to BinaryValue.ofInt(consoleBuffer.size),
                    "bufferedExceptionCount" to BinaryValue.ofInt(bufferedExceptions.size)
                )
            )
        }
        "Runtime.disable" -> {
            enabled = false
            BinaryValue.ofObject(emptyMap())
        }
        "Runtime.evaluate" -> evaluate(params, selectedElement)
        "Runtime.clearConsole", "Console.clearMessages" -> {
            consoleBuffer.clear()
            emitEvent("Runtime.consoleCleared", BinaryValue.ofObject(emptyMap()))
            BinaryValue.ofObject(emptyMap())
        }
        "Runtime.getConsoleMessages" -> {
            BinaryValue.ofObject(mapOf("messages" to BinaryValue.ofArray(consoleBuffer.toList())))
        }
        else -> BinaryValue.Null
    }

    fun recordConsoleMessage(level: String, message: String, sourceId: String, line: Int) {
        val ts = startMark.elapsedNow().inWholeMilliseconds.toDouble()
        val payload = BinaryValue.ofObject(
            linkedMapOf(
                "type" to BinaryValue.ofString(level.ifBlank { "log" }),
                "timestamp" to BinaryValue.ofDouble(ts),
                "args" to BinaryValue.ofArray(
                    listOf(
                        BinaryValue.ofObject(
                            linkedMapOf(
                                "type" to BinaryValue.ofString("string"),
                                "value" to BinaryValue.ofString(message)
                            )
                        )
                    )
                ),
                "stackTrace" to BinaryValue.ofObject(
                    linkedMapOf(
                        "callFrames" to BinaryValue.ofArray(
                            listOf(
                                BinaryValue.ofObject(
                                    linkedMapOf(
                                        "url" to BinaryValue.ofString(sourceId),
                                        "lineNumber" to BinaryValue.ofInt(line)
                                    )
                                )
                            )
                        )
                    )
                )
            )
        )
        consoleBuffer.add(payload)
        while (consoleBuffer.size > MAX_CONSOLE_ENTRIES) {
            consoleBuffer.removeAt(0)
        }
        if (enabled) {
            emitEvent("Runtime.consoleAPICalled", payload)
        }
    }

    fun recordException(errorText: String) {
        val ts = startMark.elapsedNow().inWholeMilliseconds.toDouble()
        val payload = BinaryValue.ofObject(
            linkedMapOf(
                "timestamp" to BinaryValue.ofDouble(ts),
                "exceptionDetails" to BinaryValue.ofObject(
                    linkedMapOf(
                        "text" to BinaryValue.ofString(errorText),
                        "exception" to BinaryValue.ofObject(
                            linkedMapOf(
                                "type" to BinaryValue.ofString("object"),
                                "subtype" to BinaryValue.ofString("error"),
                                "description" to BinaryValue.ofString(errorText)
                            )
                        )
                    )
                )
            )
        )
        exceptionBuffer.add(payload)
        while (exceptionBuffer.size > MAX_CONSOLE_ENTRIES) {
            exceptionBuffer.removeAt(0)
        }
        if (enabled) {
            emitEvent("Runtime.exceptionThrown", payload)
        }
    }

    private fun evaluate(params: BinaryValue, selectedElement: WebDomElement?): BinaryValue {
        val expression = params["expression"]?.asString().orEmpty()
        installConsoleHelpers(selectedElement)
        return try {
            val rawVal = preprocessAndCompileEval(expression)
            pumpAfterEval()
            BinaryValue.ofObject(
                mapOf("result" to toRemoteObject(rawVal))
            )
        } catch (t: Throwable) {
            val msg = formatThrowable(t)
            recordException(msg)
            BinaryValue.ofObject(
                linkedMapOf(
                    "result" to BinaryValue.ofObject(
                        linkedMapOf(
                            "type" to BinaryValue.ofString("object"),
                            "subtype" to BinaryValue.ofString("error"),
                            "description" to BinaryValue.ofString(msg)
                        )
                    ),
                    "exceptionDetails" to BinaryValue.ofObject(
                        linkedMapOf(
                            "text" to BinaryValue.ofString(msg),
                            "exception" to BinaryValue.ofObject(
                                linkedMapOf(
                                    "type" to BinaryValue.ofString("object"),
                                    "subtype" to BinaryValue.ofString("error"),
                                    "description" to BinaryValue.ofString(msg)
                                )
                            )
                        )
                    )
                )
            )
        }
    }

    private fun installConsoleHelpers(selectedElement: WebDomElement?) {
        val selectedJs = if (selectedElement != null) domNodeRegistry.wrapNode(selectedElement) else Null
        jsGlobal.setHidden("\$0", selectedJs)
        val helperScript = """
            if (typeof globalThis.$ !== 'function') {
              globalThis.$ = function(sel, ctx) { return (ctx || document).querySelector(sel); };
            }
            if (typeof globalThis.$$ !== 'function') {
              globalThis.$$ = function(sel, ctx) { return Array.prototype.slice.call((ctx || document).querySelectorAll(sel)); };
            }
        """.trimIndent()
        try {
            preprocessAndCompileEval(helperScript)
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            println("[GenericUI DevTools] Runtime helper install skipped: ${t.message}")
        }
    }

    private fun toRemoteObject(value: BaseObject): BinaryValue {
        val map = LinkedHashMap<String, BinaryValue>()
        when {
            value === Undefined -> {
                map["type"] = BinaryValue.ofString("undefined")
            }
            value === Null -> {
                map["type"] = BinaryValue.ofString("object")
                map["subtype"] = BinaryValue.ofString("null")
                map["value"] = BinaryValue.Null
                map["description"] = BinaryValue.ofString("null")
            }
            value is JSBoolean.Instance -> {
                map["type"] = BinaryValue.ofString("boolean")
                map["value"] = BinaryValue.ofBoolean(value.value)
                map["description"] = BinaryValue.ofString(value.value.toString())
            }
            value is JSNumber.Instance -> {
                val d = value.value
                map["type"] = BinaryValue.ofString("number")
                when {
                    d.isNaN() -> map["unserializableValue"] = BinaryValue.ofString("NaN")
                    d.isInfinite() -> map["unserializableValue"] = BinaryValue.ofString(if (d > 0) "Infinity" else "-Infinity")
                    d == floor(d) && d in -9007199254740991.0..9007199254740991.0 -> {
                        map["value"] = BinaryValue.ofLong(d.toLong())
                    }
                    else -> map["value"] = BinaryValue.ofDouble(d)
                }
                map["description"] = BinaryValue.ofString(d.toString())
            }
            value is JSString.Instance -> {
                map["type"] = BinaryValue.ofString("string")
                map["value"] = BinaryValue.ofString(value.string)
                map["description"] = BinaryValue.ofString(value.string)
            }
            else -> {
                val isFn = value.typeOf() == "function"
                if (isFn) {
                    map["type"] = BinaryValue.ofString("function")
                    map["description"] = BinaryValue.ofString(value.toString())
                } else {
                    map["type"] = BinaryValue.ofString("object")
                    if (value is AbstractArray<*>) {
                        map["subtype"] = BinaryValue.ofString("array")
                    }
                    val desc = formatObjectDescription(value)
                    map["description"] = BinaryValue.ofString(desc)
                    map["value"] = BinaryValue.ofString(desc)
                }
            }
        }
        return BinaryValue.ofObject(map)
    }

    private fun formatObjectDescription(value: BaseObject): String {
        val jsonObj = jsGlobal.get("JSON", Scopable.OR_NULL)
        val stringify = jsonObj?.get("stringify", Scopable.OR_NULL) as? BaseFunction
        val serialized = try {
            stringify?.call(jsonObj, value)?.takeIf { it !== Undefined }?.toString()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            null
        }
        return serialized ?: value.toString()
    }

    private fun formatThrowable(t: Throwable): String {
        if (t is JSError.Thrown) {
            val obj = t.what
            val msg = obj.get("message", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
            val name = obj.get("name", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
            return if (!name.isNullOrEmpty() && !msg.isNullOrEmpty()) "$name: $msg" else obj.toString()
        }
        if (t is JSError.JavaException) {
            return t.message
        }
        return t.message ?: t::class.simpleName ?: "JavaScriptError"
    }
}
