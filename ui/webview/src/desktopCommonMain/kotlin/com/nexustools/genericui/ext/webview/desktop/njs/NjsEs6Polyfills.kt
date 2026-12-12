package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.njs.compiler.NjsDynamoRuntimeHooks
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.ArrayBuffer
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Date
import com.nexustools.njs.runtime.Float32Array
import com.nexustools.njs.runtime.Float64Array
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Int16Array
import com.nexustools.njs.runtime.Int32Array
import com.nexustools.njs.runtime.Int8Array
import com.nexustools.njs.runtime.JSBoolean
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSNumber
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Or
import com.nexustools.njs.runtime.RegEx
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Symbol
import com.nexustools.njs.runtime.Uint16Array
import com.nexustools.njs.runtime.Uint32Array
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Uint8ClampedArray
import com.nexustools.njs.runtime.Undefined

/**
 * Installs complete ES6+ standard library extensions onto an NJS [Global]:
 * `Map`, `Set`, `WeakMap`, `WeakSet`, `ArrayBuffer`, `DataView`, full `String.prototype` /
 * `Array.prototype` / `Object` / `Promise` (`race`, `allSettled`, `any`, `finally`) / `Number` /
 * `Math`, error constructors (`TypeError`, `RangeError`, `SyntaxError`, `ReferenceError`, `DOMException`),
 * URI encoders, `structuredClone`, `Symbol.toStringTag`/`for`, and `TypedArray` helpers.
 */
object NjsEs6Polyfills {

    private class SameValueZeroKey(val raw: BaseObject) {
        private val kind: Int
        private val boolVal: Boolean
        private val numBits: Long
        private val strVal: String?
        private val hash: Int

        init {
            when {
                raw === Undefined -> {
                    kind = 0; boolVal = false; numBits = 0L; strVal = null; hash = 0
                }
                raw === Null -> {
                    kind = 1; boolVal = false; numBits = 0L; strVal = null; hash = 1
                }
                raw is JSBoolean.Instance -> {
                    kind = 2; boolVal = raw.value; numBits = 0L; strVal = null
                    hash = if (boolVal) 1231 else 1237
                }
                raw is JSNumber.Instance -> {
                    kind = 3; boolVal = false; strVal = null
                    val d = raw.value
                    numBits = when {
                        d.isNaN() -> Double.NaN.toBits()
                        d == 0.0 -> 0L
                        else -> d.toBits()
                    }
                    hash = (numBits xor (numBits ushr 32)).toInt()
                }
                raw is JSString.Instance -> {
                    kind = 4; boolVal = false; numBits = 0L; strVal = raw.string
                    hash = 31 + strVal.hashCode()
                }
                else -> {
                    kind = 5; boolVal = false; numBits = 0L; strVal = null
                    hash = raw.hashCode()
                }
            }
        }

        override fun hashCode(): Int = hash

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is SameValueZeroKey || kind != other.kind) return false
            return when (kind) {
                0, 1 -> true
                2 -> boolVal == other.boolVal
                3 -> numBits == other.numBits
                4 -> strVal == other.strVal
                else -> raw === other.raw
            }
        }
    }

    private class IdentityKey(val raw: BaseObject) {
        private val hash: Int = raw.hashCode()
        override fun hashCode(): Int = hash
        override fun equals(other: Any?): Boolean = other is IdentityKey && other.raw === raw
    }

    fun install(global: Global, scheduler: NjsEventScheduler) {
        installErrorTypes(global)
        installSymbolExtensions(global)
        installStringExtensions(global)
        installArrayExtensions(global)
        installObjectExtensions(global)
        installNumberAndMathExtensions(global)
        installPromiseExtensions(global)
        installUriFunctions(global)
        installMapAndSet(global)
        installWeakCollectionsProxyAndReflect(global)
        installArrayBufferAndTypedArrayHelpers(global)
        installStructuredCloneAndMicrotask(global, scheduler)
    }

    private fun installErrorTypes(global: Global) {
        val baseError = global.Error
        fun configureSubtype(ctor: AbstractFunction, subtypeName: String) {
            ctor.setPrototypeOf(baseError)
            (ctor.prototype() as? GenericObject)?.let { p ->
                p.setPrototypeOf(baseError.prototype())
                p.setHidden("name", global.wrap(subtypeName))
                p.setHidden("message", global.wrap(""))
            }
        }
        fun createErrorInstance(
            proto: BaseObject,
            defaultName: String,
            instanceName: String,
            msgArg: BaseObject?
        ): JSError.Instance {
            val stackSuffix = global.activeStackTraceProvider?.invoke()?.let { "\n$it" }.orEmpty()
            val msg = msgArg?.takeIf { it !== Undefined }?.toString()
            val header = if (msg != null) "$instanceName: $msg" else instanceName
            return JSError.Instance(
                global.String!!, baseError, global.Symbol.iteratorSymbol, global.Number!!,
                defaultName, msg, "$header$stackSuffix", proto
            )
        }

        for (errType in listOf("TypeError", "RangeError", "SyntaxError", "ReferenceError", "URIError")) {
            val ctor = object : AbstractFunction(global) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
                override fun construct(vararg params: BaseObject): BaseObject =
                    createErrorInstance(prototype(), errType, errType, params.getOrNull(0))
                override fun name(): String = errType
            }
            configureSubtype(ctor, errType)
            global.setHidden(errType, ctor)
        }
        val domExceptionCtor = object : AbstractFunction(global) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val exName = params.getOrNull(1)?.takeIf { it !== Undefined }?.toString() ?: "Error"
                return createErrorInstance(prototype(), exName, exName, params.getOrNull(0)).apply {
                    if (exName != "DOMException") {
                        set("name", global.wrap(exName))
                    }
                    params.getOrNull(0)?.takeIf { it !== Undefined }?.let {
                        set("message", global.wrap(it.toString()))
                    }
                }
            }
            override fun name(): String = "DOMException"
        }
        configureSubtype(domExceptionCtor, "DOMException")
        global.setHidden("DOMException", domExceptionCtor)

        val aggregateErrorCtor = object : AbstractFunction(global) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val errArg = params.getOrNull(0)
                val errList = errArg?.let { consumeIterable(global, it) } ?: emptyList()
                val errorsArr = GenericArray(global, global.Array, errList.map { it as BaseObject? }.toTypedArray())
                return createErrorInstance(prototype(), "AggregateError", "AggregateError", params.getOrNull(1)).apply {
                    set("errors", errorsArr)
                }
            }
            override fun name(): String = "AggregateError"
        }
        configureSubtype(aggregateErrorCtor, "AggregateError")
        global.setHidden("AggregateError", aggregateErrorCtor)
    }

    private fun installSymbolExtensions(global: Global) {
        val sym = global.Symbol
        val registry = LinkedHashMap<String, Symbol.Instance>()
        for (wellKnown in listOf(
            "toStringTag", "species", "asyncIterator", "hasInstance",
            "isConcatSpreadable", "match", "replace", "search",
            "split", "toPrimitive", "dispose", "observable"
        )) {
            if (sym.get(wellKnown, Scopable.OR_NULL) == null) {
                sym.setHidden(wellKnown, sym.create("Symbol.$wellKnown"))
            }
        }
        sym.setHidden("for", object : AbstractFunction(global) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                val key = params.getOrNull(0)?.toString().orEmpty()
                return registry.getOrPut(key) { sym.create(key) }
            }
        })
        sym.setHidden("keyFor", object : AbstractFunction(global) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                val target = params.getOrNull(0)
                val match = registry.entries.firstOrNull { it.value === target }?.key
                return if (match != null) global.wrap(match) else Undefined
            }
        })
    }

    private fun installStringExtensions(global: Global) {
        val proto = global.String!!.prototype() as? GenericObject ?: return
        proto.setHidden("startsWith", fn(global, "startsWith") { _this, params ->
            val s = _this.toString()
            val prefix = (params.getOrNull(0) ?: Undefined).toString()
            val pos = params.getOrNull(1)?.takeIf { it !== Undefined }?.toInt()?.coerceAtLeast(0) ?: 0
            global.wrap(s.regionMatches(pos, prefix, 0, prefix.length))
        })
        proto.setHidden("endsWith", fn(global, "endsWith") { _this, params ->
            val s = _this.toString()
            val suffix = (params.getOrNull(0) ?: Undefined).toString()
            val endLen = params.getOrNull(1)?.takeIf { it !== Undefined }?.toInt()?.coerceIn(0, s.length) ?: s.length
            global.wrap(endLen >= suffix.length && s.regionMatches(endLen - suffix.length, suffix, 0, suffix.length))
        })
        proto.setHidden("includes", fn(global, "includes") { _this, params ->
            val s = _this.toString()
            val needle = (params.getOrNull(0) ?: Undefined).toString()
            val pos = params.getOrNull(1)?.takeIf { it !== Undefined }?.toInt()?.coerceAtLeast(0) ?: 0
            global.wrap(s.indexOf(needle, pos) >= 0)
        })
        proto.setHidden("repeat", fn(global, "repeat") { _this, params ->
            val count = (params.getOrNull(0)?.toInt() ?: 0).coerceAtLeast(0)
            global.wrap(_this.toString().repeat(count))
        })
        proto.setHidden("padStart", fn(global, "padStart") { _this, params ->
            val s = _this.toString()
            val targetLen = params.getOrNull(0)?.toInt() ?: 0
            val pad = params.getOrNull(1)?.takeIf { it !== Undefined }?.toString()?.ifEmpty { " " } ?: " "
            if (s.length >= targetLen) global.wrap(s)
            else {
                val needed = targetLen - s.length
                val prefix = buildString {
                    while (length < needed) append(pad)
                }.substring(0, needed)
                global.wrap(prefix + s)
            }
        })
        proto.setHidden("padEnd", fn(global, "padEnd") { _this, params ->
            val s = _this.toString()
            val targetLen = params.getOrNull(0)?.toInt() ?: 0
            val pad = params.getOrNull(1)?.takeIf { it !== Undefined }?.toString()?.ifEmpty { " " } ?: " "
            if (s.length >= targetLen) global.wrap(s)
            else {
                val needed = targetLen - s.length
                val suffix = buildString {
                    while (length < needed) append(pad)
                }.substring(0, needed)
                global.wrap(s + suffix)
            }
        })
        proto.setHidden("trimStart", fn(global, "trimStart") { _this, _ -> global.wrap(_this.toString().trimStart()) })
        proto.setHidden("trimLeft", fn(global, "trimLeft") { _this, _ -> global.wrap(_this.toString().trimStart()) })
        proto.setHidden("trimEnd", fn(global, "trimEnd") { _this, _ -> global.wrap(_this.toString().trimEnd()) })
        proto.setHidden("trimRight", fn(global, "trimRight") { _this, _ -> global.wrap(_this.toString().trimEnd()) })
        proto.setHidden("charAt", fn(global, "charAt") { _this, params ->
            val s = _this.toString()
            val idx = params.getOrNull(0)?.toInt() ?: 0
            global.wrap(if (idx in s.indices) s[idx].toString() else "")
        })
        proto.setHidden("charCodeAt", fn(global, "charCodeAt") { _this, params ->
            val s = _this.toString()
            val idx = params.getOrNull(0)?.toInt() ?: 0
            if (idx in s.indices) global.wrap(s[idx].code.toDouble()) else global.NaN
        })
        proto.setHidden("codePointAt", fn(global, "codePointAt") { _this, params ->
            val s = _this.toString()
            val idx = params.getOrNull(0)?.toInt() ?: 0
            if (idx in s.indices) global.wrap(s[idx].code.toDouble()) else Undefined
        })
        proto.setHidden("lastIndexOf", fn(global, "lastIndexOf") { _this, params ->
            val s = _this.toString()
            val needle = params.getOrNull(0)?.toString().orEmpty()
            val fromIdx = params.getOrNull(1)?.takeIf { it !== Undefined }?.toInt() ?: s.length
            global.wrap(s.lastIndexOf(needle, fromIdx.coerceIn(0, s.length)).toDouble())
        })
        proto.setHidden("replaceAll", fn(global, "replaceAll") { _this, params ->
            val s = _this.toString()
            val search = params.getOrNull(0)?.toString().orEmpty()
            val rep = params.getOrNull(1)?.toString().orEmpty()
            global.wrap(if (search.isEmpty()) s else s.replace(search, rep))
        })
        proto.setHidden("concat", fn(global, "concat") { _this, params ->
            val sb = StringBuilder(_this.toString())
            for (p in params) sb.append(p.toString())
            global.wrap(sb.toString())
        })
        proto.set(global.Symbol.iteratorSymbol, fn(global, "[Symbol.iterator]") { _this, _ ->
            val s = _this.toString()
            createJsIterator(global, s.map { global.wrap(it.toString()) })
        })
    }

    private fun hasArrayIndex(arr: BaseObject, index: Int): Boolean =
        if (arr is AbstractArray<*>) {
            arr.hasIndex(index)
        } else {
            arr.hasOwnProperty(index.toString()) || arr.`in`(index.toString())
        }

    private fun installArrayExtensions(global: Global) {
        val proto = global.Array.prototype() as? GenericObject ?: return

        proto.setHidden("includes", fn(global, "includes") { _this, params ->
            val target = params.getOrNull(0) ?: Undefined
            val len = _this.get("length").toInt()
            val rawFrom = params.getOrNull(1)?.takeIf { it !== Undefined }?.toInt() ?: 0
            val from = if (rawFrom < 0) (len + rawFrom).coerceAtLeast(0) else rawFrom
            for (i in from until len) {
                if (sameValueZero(_this.get(i), target)) return@fn global.wrap(true)
            }
            global.wrap(false)
        })
        proto.setHidden("indexOf", fn(global, "indexOf") { _this, params ->
            val target = params.getOrNull(0) ?: Undefined
            val len = _this.get("length").toInt()
            val rawFrom = params.getOrNull(1)?.takeIf { it !== Undefined }?.toInt() ?: 0
            val from = if (rawFrom < 0) (len + rawFrom).coerceAtLeast(0) else rawFrom
            for (i in from until len) {
                if (!hasArrayIndex(_this, i)) continue
                if (strictEq(_this.get(i), target)) return@fn global.wrap(i.toDouble())
            }
            global.wrap(-1.0)
        })
        proto.setHidden("lastIndexOf", fn(global, "lastIndexOf") { _this, params ->
            val target = params.getOrNull(0) ?: Undefined
            val len = _this.get("length").toInt()
            if (len == 0) return@fn global.wrap(-1.0)
            val rawFrom = params.getOrNull(1)?.takeIf { it !== Undefined }?.toInt() ?: (len - 1)
            val from = if (rawFrom < 0) len + rawFrom else rawFrom.coerceAtMost(len - 1)
            for (i in from downTo 0) {
                if (!hasArrayIndex(_this, i)) continue
                if (strictEq(_this.get(i), target)) return@fn global.wrap(i.toDouble())
            }
            global.wrap(-1.0)
        })
        proto.setHidden("filter", fn(global, "filter") { _this, params ->
            val cb = params.getOrNull(0) as? BaseFunction ?: return@fn GenericArray(global)
            val thisArg = params.getOrNull(1) ?: Undefined
            val len = _this.get("length").toInt()
            val out = ArrayList<BaseObject?>()
            for (i in 0 until len) {
                if (!hasArrayIndex(_this, i)) continue
                val item = _this.get(i)
                if (cb.call(thisArg, item, global.wrap(i.toDouble()), _this).toBool()) {
                    out.add(item)
                }
            }
            GenericArray(global, global.Array, out.toTypedArray())
        })
        proto.setHidden("find", fn(global, "find") { _this, params ->
            val cb = params.getOrNull(0) as? BaseFunction ?: return@fn Undefined
            val thisArg = params.getOrNull(1) ?: Undefined
            val len = _this.get("length").toInt()
            for (i in 0 until len) {
                val item = _this.get(i)
                if (cb.call(thisArg, item, global.wrap(i.toDouble()), _this).toBool()) return@fn item
            }
            Undefined
        })
        proto.setHidden("findIndex", fn(global, "findIndex") { _this, params ->
            val cb = params.getOrNull(0) as? BaseFunction ?: return@fn global.wrap(-1.0)
            val thisArg = params.getOrNull(1) ?: Undefined
            val len = _this.get("length").toInt()
            for (i in 0 until len) {
                val item = _this.get(i)
                if (cb.call(thisArg, item, global.wrap(i.toDouble()), _this).toBool()) return@fn global.wrap(i.toDouble())
            }
            global.wrap(-1.0)
        })
        proto.setHidden("some", fn(global, "some") { _this, params ->
            val cb = params.getOrNull(0) as? BaseFunction ?: return@fn global.wrap(false)
            val thisArg = params.getOrNull(1) ?: Undefined
            val len = _this.get("length").toInt()
            for (i in 0 until len) {
                if (!hasArrayIndex(_this, i)) continue
                if (cb.call(thisArg, _this.get(i), global.wrap(i.toDouble()), _this).toBool()) return@fn global.wrap(true)
            }
            global.wrap(false)
        })
        proto.setHidden("every", fn(global, "every") { _this, params ->
            val cb = params.getOrNull(0) as? BaseFunction ?: return@fn global.wrap(true)
            val thisArg = params.getOrNull(1) ?: Undefined
            val len = _this.get("length").toInt()
            for (i in 0 until len) {
                if (!hasArrayIndex(_this, i)) continue
                if (!cb.call(thisArg, _this.get(i), global.wrap(i.toDouble()), _this).toBool()) return@fn global.wrap(false)
            }
            global.wrap(true)
        })
        proto.setHidden("reduce", fn(global, "reduce") { _this, params ->
            val cb = params.getOrNull(0) as? BaseFunction ?: return@fn Undefined
            val len = _this.get("length").toInt()
            var start = 0
            var acc = if (params.size >= 2) {
                params[1]
            } else {
                while (start < len && !hasArrayIndex(_this, start)) start++
                if (start >= len) return@fn Undefined
                _this.get(start++)
            }
            for (i in start until len) {
                if (!hasArrayIndex(_this, i)) continue
                acc = cb.call(Undefined, acc, _this.get(i), global.wrap(i.toDouble()), _this)
            }
            acc
        })
        proto.setHidden("concat", fn(global, "concat") { _this, params ->
            val out = ArrayList<BaseObject?>()
            val len = _this.get("length").toInt()
            for (i in 0 until len) out.add(if (hasArrayIndex(_this, i)) _this.get(i) else null)
            for (arg in params) {
                if (arg is GenericArray || arg is AbstractArray<*>) {
                    val al = arg.get("length").toInt()
                    for (j in 0 until al) out.add(if (hasArrayIndex(arg, j)) arg.get(j) else null)
                } else {
                    out.add(arg)
                }
            }
            GenericArray(global, global.Array, out.toTypedArray())
        })
        proto.setHidden("reverse", fn(global, "reverse") { _this, _ ->
            val len = _this.get("length").toInt()
            for (i in 0 until len / 2) {
                val a = _this.get(i)
                val b = _this.get(len - 1 - i)
                _this.set(i, b)
                _this.set(len - 1 - i, a)
            }
            _this
        })
        proto.setHidden("shift", fn(global, "shift") { _this, _ ->
            val len = _this.get("length").toInt()
            if (len <= 0) return@fn Undefined
            val first = _this.get(0)
            for (i in 0 until len - 1) {
                _this.set(i, _this.get(i + 1))
            }
            _this.delete(len - 1)
            _this.set("length", global.wrap((len - 1).toDouble()), _this)
            first
        })
        proto.setHidden("unshift", fn(global, "unshift") { _this, params ->
            val len = _this.get("length").toInt()
            val shiftBy = params.size
            for (i in len - 1 downTo 0) {
                _this.set(i + shiftBy, _this.get(i))
            }
            for (i in params.indices) {
                _this.set(i, params[i])
            }
            global.wrap((len + shiftBy).toDouble())
        })
        proto.setHidden("splice", fn(global, "splice") { _this, params ->
            val len = _this.get("length").toInt()
            val rawStart = params.getOrNull(0)?.takeIf { it !== Undefined }?.toInt() ?: 0
            val start = if (rawStart < 0) (len + rawStart).coerceAtLeast(0) else rawStart.coerceAtMost(len)
            val delCount = when {
                params.isEmpty() -> 0
                params.size == 1 -> (len - start).coerceAtLeast(0)
                else -> (params[1].takeIf { it !== Undefined }?.toInt() ?: 0).coerceIn(0, len - start)
            }
            val removed = ArrayList<BaseObject?>(delCount)
            for (i in 0 until delCount) removed.add(_this.get(start + i))
            val tail = ArrayList<BaseObject>()
            for (i in start + delCount until len) tail.add(_this.get(i))
            val items = if (params.size > 2) params.drop(2) else emptyList()
            var write = start
            for (item in items) _this.set(write++, item)
            for (t in tail) _this.set(write++, t)
            for (k in write until len) _this.delete(k)
            _this.set("length", global.wrap(write.toDouble()), _this)
            GenericArray(global, global.Array, removed.toTypedArray())
        })
        proto.setHidden("flat", fn(global, "flat") { _this, params ->
            val depth = params.getOrNull(0)?.takeIf { it !== Undefined }?.toInt() ?: 1
            val out = ArrayList<BaseObject?>()
            fun flatten(arr: BaseObject, d: Int) {
                val l = arr.get("length").toInt()
                for (i in 0 until l) {
                    if (!hasArrayIndex(arr, i)) continue
                    val el = arr.get(i)
                    if (d > 0 && (el is GenericArray || el is AbstractArray<*>)) {
                        flatten(el, d - 1)
                    } else {
                        out.add(el)
                    }
                }
            }
            flatten(_this, depth)
            GenericArray(global, global.Array, out.toTypedArray())
        })
        proto.setHidden("entries", fn(global, "entries") { _this, _ ->
            val len = _this.get("length").toInt()
            val items = List<BaseObject>(len) { idx ->
                GenericArray(global, global.Array, arrayOf(global.wrap(idx.toDouble()), _this.get(idx)))
            }
            createJsIterator(global, items)
        })
        proto.setHidden("keys", fn(global, "keys") { _this, _ ->
            val len = _this.get("length").toInt()
            val items = List<BaseObject>(len) { idx -> global.wrap(idx.toDouble()) }
            createJsIterator(global, items)
        })
        val valuesFn = fn(global, "values") { _this, _ ->
            val len = _this.get("length").toInt()
            val items = List<BaseObject>(len) { idx -> _this.get(idx) }
            createJsIterator(global, items)
        }
        proto.setHidden("values", valuesFn)
        proto.set(global.Symbol.iteratorSymbol, valuesFn)
    }

    private fun installObjectExtensions(global: Global) {
        val objCtor = global.Object
        objCtor.setHidden("values", fn(global, "values") { _, params ->
            val target = params.getOrNull(0) ?: return@fn GenericArray(global)
            val vals = target.keys().map { target.get(it) as BaseObject? }.toTypedArray()
            GenericArray(global, global.Array, vals)
        })
        objCtor.setHidden("entries", fn(global, "entries") { _, params ->
            val target = params.getOrNull(0) ?: return@fn GenericArray(global)
            val pairs = target.keys().map { k ->
                GenericArray(global, global.Array, arrayOf(global.wrap(k), target.get(k))) as BaseObject?
            }.toTypedArray()
            GenericArray(global, global.Array, pairs)
        })
        objCtor.setHidden("fromEntries", fn(global, "fromEntries") { _, params ->
            val iterable = params.getOrNull(0) ?: return@fn GenericObject(global)
            val res = GenericObject(global)
            val items = consumeIterable(global, iterable)
            if (items != null) {
                for (entry in items) {
                    val k = entry.get(0).toString()
                    val v = entry.get(1)
                    res.set(k, v)
                }
            } else {
                val len = iterable.get("length").toInt()
                for (i in 0 until len) {
                    val entry = iterable.get(i)
                    val k = entry.get(0).toString()
                    val v = entry.get(1)
                    res.set(k, v)
                }
            }
            res
        })
        objCtor.setHidden("hasOwn", fn(global, "hasOwn") { _, params ->
            val obj = params.getOrNull(0) ?: return@fn global.wrap(false)
            val key = params.getOrNull(1)?.toString().orEmpty()
            global.wrap(obj.hasOwnProperty(key))
        })
        objCtor.setHidden("is", fn(global, "is") { _, params ->
            val a = params.getOrNull(0) ?: Undefined
            val b = params.getOrNull(1) ?: Undefined
            if (a is JSNumber.Instance && b is JSNumber.Instance && a.value.isNaN() && b.value.isNaN()) {
                global.wrap(true)
            } else {
                global.wrap(strictEq(a, b))
            }
        })
        // freeze/seal/preventExtensions/isFrozen/isSealed/isExtensible/defineProperties are provided natively by JSObject.
    }

    private fun installNumberAndMathExtensions(global: Global) {
        val numCtor = global.Number ?: return
        numCtor.setHidden("isFinite", fn(global, "isFinite") { _, params ->
            val v = params.getOrNull(0)
            global.wrap(v is JSNumber.Instance && v.value.isFinite())
        })
        numCtor.setHidden("isNaN", fn(global, "isNaN") { _, params ->
            val v = params.getOrNull(0)
            global.wrap(v is JSNumber.Instance && v.value.isNaN())
        })
        numCtor.setHidden("isInteger", fn(global, "isInteger") { _, params ->
            val v = params.getOrNull(0)
            global.wrap(v is JSNumber.Instance && v.value.isFinite() && v.value == kotlin.math.floor(v.value))
        })
        numCtor.setHidden("parseInt", global.get("parseInt"))
        numCtor.setHidden("parseFloat", global.get("parseFloat"))
        numCtor.setHidden("MAX_SAFE_INTEGER", global.wrap(9007199254740991.0))
        numCtor.setHidden("MIN_SAFE_INTEGER", global.wrap(-9007199254740991.0))
        numCtor.setHidden("EPSILON", global.wrap(2.220446049250313E-16))
        if (global.get("BigInt", Scopable.OR_NULL) == null) {
            global.setHidden("BigInt", fn(global, "BigInt") { _, params ->
                val raw = params.getOrNull(0) ?: Undefined
                when (raw) {
                    is JSNumber.Instance -> global.wrap(kotlin.math.truncate(raw.value))
                    is JSBoolean.Instance -> global.wrap(if (raw.value) 1.0 else 0.0)
                    else -> {
                        val s = raw.toString().trim().replace("_", "").let { if (it.endsWith('n')) it.dropLast(1) else it }
                        val parsed = when {
                            s.isEmpty() -> 0.0
                            s.startsWith("0x", ignoreCase = true) -> s.substring(2).toLongOrNull(16)?.toDouble() ?: 0.0
                            s.startsWith("0b", ignoreCase = true) -> s.substring(2).toLongOrNull(2)?.toDouble() ?: 0.0
                            s.startsWith("0o", ignoreCase = true) -> s.substring(2).toLongOrNull(8)?.toDouble() ?: 0.0
                            else -> s.toLongOrNull()?.toDouble() ?: s.toDoubleOrNull()?.let { kotlin.math.truncate(it) } ?: 0.0
                        }
                        global.wrap(parsed)
                    }
                }
            })
        }

        val mathObj = global.get("Math", Scopable.OR_NULL)
        if (mathObj != null) {
            mathObj.set("hypot", fn(global, "hypot") { _, params ->
                var sum = 0.0
                for (p in params) {
                    val d = p.toDouble()
                    sum += d * d
                }
                global.wrap(kotlin.math.sqrt(sum))
            })
            mathObj.set("trunc", fn(global, "trunc") { _, params ->
                val d = params.getOrNull(0)?.toDouble() ?: Double.NaN
                global.wrap(kotlin.math.truncate(d))
            })
            mathObj.set("sign", fn(global, "sign") { _, params ->
                val d = params.getOrNull(0)?.toDouble() ?: Double.NaN
                global.wrap(kotlin.math.sign(d))
            })
        }
    }

    private fun installPromiseExtensions(global: Global) {
        val promiseCtor = global.Promise
        val proto = promiseCtor.prototype() as? GenericObject
        proto?.setHidden("finally", fn(global, "finally") { _this, params ->
            val onFinally = params.getOrNull(0) as? BaseFunction
            if (_this is JSPromise.Instance && onFinally != null) {
                _this.then(fn(global, "onFinallyOk") { _, args ->
                    onFinally.call(Undefined)
                    args.getOrNull(0) ?: Undefined
                }, fn(global, "onFinallyErr") { _, args ->
                    onFinally.call(Undefined)
                    throw JSError.Thrown(args.getOrNull(0) ?: Undefined)
                })
            } else {
                _this
            }
        })
        promiseCtor.setHidden("race", fn(global, "Promise_race") { _, params ->
            val listObj = params.getOrNull(0) ?: GenericArray(global)
            val inst = JSPromise.Instance(global, promiseCtor)
            val len = listObj.get("length").toInt()
            for (i in 0 until len) {
                val p = listObj.get(i)
                if (p is JSPromise.Instance) {
                    p.then(fn(global, "ok") { _, a -> inst.resolve(a.getOrNull(0) ?: Undefined); Undefined },
                        fn(global, "err") { _, a -> inst.reject(a.getOrNull(0) ?: Undefined); Undefined })
                } else {
                    inst.resolve(p)
                    break
                }
            }
            inst
        })
        promiseCtor.setHidden("allSettled", fn(global, "Promise_allSettled") { _, params ->
            val listObj = params.getOrNull(0) ?: GenericArray(global)
            val len = listObj.get("length").toInt()
            val master = JSPromise.Instance(global, promiseCtor)
            if (len == 0) {
                master.resolve(GenericArray(global))
                return@fn master
            }
            val out = arrayOfNulls<BaseObject>(len)
            var done = 0
            for (i in 0 until len) {
                val item = listObj.get(i)
                val p = if (item is JSPromise.Instance) item else JSPromise.Instance(global, promiseCtor).apply { resolve(item) }
                val idx = i
                p.then(fn(global, "fulfilled") { _, args ->
                    out[idx] = GenericObject(global).apply {
                        set("status", global.wrap("fulfilled"))
                        set("value", args.getOrNull(0) ?: Undefined)
                    }
                    if (++done == len) master.resolve(GenericArray(global, global.Array, out))
                    Undefined
                }, fn(global, "rejected") { _, args ->
                    out[idx] = GenericObject(global).apply {
                        set("status", global.wrap("rejected"))
                        set("reason", args.getOrNull(0) ?: Undefined)
                    }
                    if (++done == len) master.resolve(GenericArray(global, global.Array, out))
                    Undefined
                })
            }
            master
        })
    }

    private fun installUriFunctions(global: Global) {
        global.setHidden("encodeURIComponent", fn(global, "encodeURIComponent") { _, params ->
            global.wrap(percentEncode(params.getOrNull(0)?.toString().orEmpty(), keepUriReserved = false))
        })
        global.setHidden("encodeURI", fn(global, "encodeURI") { _, params ->
            global.wrap(percentEncode(params.getOrNull(0)?.toString().orEmpty(), keepUriReserved = true))
        })
        global.setHidden("decodeURIComponent", fn(global, "decodeURIComponent") { _, params ->
            global.wrap(percentDecode(params.getOrNull(0)?.toString().orEmpty()))
        })
        global.setHidden("decodeURI", fn(global, "decodeURI") { _, params ->
            global.wrap(percentDecode(params.getOrNull(0)?.toString().orEmpty()))
        })
    }

    private fun installMapAndSet(global: Global) {
        fun normalizeKey(key: BaseObject): BaseObject =
            if (key is JSNumber.Instance && key.value == 0.0) global.wrap(0.0) else key

        val mapCtor = object : AbstractFunction(global) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val entries = LinkedHashMap<SameValueZeroKey, BaseObject>()
                val inst = GenericObject(this, global)

                inst.defineProperty("size", fn(global, "get_size") { _, _ -> global.wrap(entries.size.toDouble()) }, global.NOOP)
                inst.setHidden("set", fn(global, "set") { _, args ->
                    val normK = normalizeKey(args.getOrNull(0) ?: Undefined)
                    val v = args.getOrNull(1) ?: Undefined
                    entries[SameValueZeroKey(normK)] = v
                    inst
                })
                inst.setHidden("get", fn(global, "get") { _, args ->
                    entries[SameValueZeroKey(args.getOrNull(0) ?: Undefined)] ?: Undefined
                })
                inst.setHidden("has", fn(global, "has") { _, args ->
                    global.wrap(entries.containsKey(SameValueZeroKey(args.getOrNull(0) ?: Undefined)))
                })
                inst.setHidden("delete", fn(global, "delete") { _, args ->
                    global.wrap(entries.remove(SameValueZeroKey(args.getOrNull(0) ?: Undefined)) != null)
                })
                inst.setHidden("clear", fn(global, "clear") { _, _ -> entries.clear(); Undefined })
                inst.setHidden("forEach", fn(global, "forEach") { _, args ->
                    val cb = args.getOrNull(0) as? BaseFunction ?: return@fn Undefined
                    val thisArg = args.getOrNull(1) ?: Undefined
                    val snapshot = entries.entries.map { it.key.raw to it.value }
                    for ((k, v) in snapshot) cb.call(thisArg, v, k, inst)
                    Undefined
                })
                inst.setHidden("keys", fn(global, "keys") { _, _ ->
                    createJsIterator(global, entries.keys.map { it.raw })
                })
                inst.setHidden("values", fn(global, "values") { _, _ ->
                    createJsIterator(global, entries.values.toList())
                })
                val entriesFn = fn(global, "entries") { _, _ ->
                    createJsIterator(global, entries.entries.map {
                        GenericArray(global, global.Array, arrayOf(it.key.raw, it.value))
                    })
                }
                inst.setHidden("entries", entriesFn)
                inst.set(global.Symbol.iteratorSymbol, entriesFn)

                val initArg = params.getOrNull(0)
                if (initArg != null && initArg !== Undefined && initArg !== Null) {
                    val initItems = consumeIterable(global, initArg)
                    if (initItems != null) {
                        for (pair in initItems) {
                            val normK = normalizeKey(pair.get(0))
                            entries[SameValueZeroKey(normK)] = pair.get(1)
                        }
                    } else {
                        val len = initArg.get("length").toInt()
                        for (i in 0 until len) {
                            val pair = initArg.get(i)
                            val normK = normalizeKey(pair.get(0))
                            entries[SameValueZeroKey(normK)] = pair.get(1)
                        }
                    }
                }
                return inst
            }
            override fun name(): String = "Map"
        }
        global.setHidden("Map", mapCtor)

        val setCtor = object : AbstractFunction(global) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val items = LinkedHashMap<SameValueZeroKey, BaseObject>()
                val inst = GenericObject(this, global)

                inst.defineProperty("size", fn(global, "get_size") { _, _ -> global.wrap(items.size.toDouble()) }, global.NOOP)
                inst.setHidden("add", fn(global, "add") { _, args ->
                    val normV = normalizeKey(args.getOrNull(0) ?: Undefined)
                    val sk = SameValueZeroKey(normV)
                    if (!items.containsKey(sk)) items[sk] = normV
                    inst
                })
                inst.setHidden("has", fn(global, "has") { _, args ->
                    global.wrap(items.containsKey(SameValueZeroKey(args.getOrNull(0) ?: Undefined)))
                })
                inst.setHidden("delete", fn(global, "delete") { _, args ->
                    global.wrap(items.remove(SameValueZeroKey(args.getOrNull(0) ?: Undefined)) != null)
                })
                inst.setHidden("clear", fn(global, "clear") { _, _ -> items.clear(); Undefined })
                inst.setHidden("forEach", fn(global, "forEach") { _, args ->
                    val cb = args.getOrNull(0) as? BaseFunction ?: return@fn Undefined
                    val thisArg = args.getOrNull(1) ?: Undefined
                    val snapshot = items.values.toList()
                    for (v in snapshot) cb.call(thisArg, v, v, inst)
                    Undefined
                })
                val valuesFn = fn(global, "values") { _, _ ->
                    createJsIterator(global, items.values.toList())
                }
                inst.setHidden("values", valuesFn)
                inst.setHidden("keys", valuesFn)
                val entriesFn = fn(global, "entries") { _, _ ->
                    createJsIterator(global, items.values.map {
                        GenericArray(global, global.Array, arrayOf(it, it))
                    })
                }
                inst.setHidden("entries", entriesFn)
                inst.set(global.Symbol.iteratorSymbol, valuesFn)

                val initArg = params.getOrNull(0)
                if (initArg != null && initArg !== Undefined && initArg !== Null) {
                    val initItems = consumeIterable(global, initArg)
                    if (initItems != null) {
                        for (v in initItems) {
                            val normV = normalizeKey(v)
                            val sk = SameValueZeroKey(normV)
                            if (!items.containsKey(sk)) items[sk] = normV
                        }
                    } else {
                        val len = initArg.get("length").toInt()
                        for (i in 0 until len) {
                            val normV = normalizeKey(initArg.get(i))
                            val sk = SameValueZeroKey(normV)
                            if (!items.containsKey(sk)) items[sk] = normV
                        }
                    }
                }
                return inst
            }
            override fun name(): String = "Set"
        }
        global.setHidden("Set", setCtor)

        global.Array.setHidden("from", fn(global, "Array_from") { _, params ->
            val src = params.getOrNull(0) ?: return@fn GenericArray(global)
            if (src === Undefined || src === Null) return@fn GenericArray(global)
            val mapFn = params.getOrNull(1) as? BaseFunction
            val thisArg = params.getOrNull(2) ?: Undefined
            val iterated = if (src !is GenericArray && src !is AbstractArray<*>) {
                consumeIterable(global, src)
            } else null
            if (iterated != null) {
                val arr = Array<BaseObject?>(iterated.size) { i ->
                    val item = iterated[i]
                    if (mapFn != null) mapFn.call(thisArg, item, global.wrap(i.toDouble())) else item
                }
                return@fn GenericArray(global, global.Array, arr)
            }
            val len = src.get("length").toInt().coerceAtLeast(0)
            val arr = arrayOfNulls<BaseObject>(len)
            for (i in 0 until len) {
                val item = src.get(i)
                arr[i] = if (mapFn != null) mapFn.call(thisArg, item, global.wrap(i.toDouble())) else item
            }
            GenericArray(global, global.Array, arr)
        })
    }

    private const val RAW_UINT8_CTOR_KEY = "__njsRawUint8ArrayCtor"
    private const val RAW_UINT8_CLAMPED_CTOR_KEY = "__njsRawUint8ClampedArrayCtor"

    internal fun getRawUint8ArrayCtor(global: Global): Uint8Array? =
        (global.get(RAW_UINT8_CTOR_KEY, Scopable.OR_NULL) as? Uint8Array)
            ?: (global.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array)

    internal fun createUint8ArrayFromBytes(global: Global, bytes: ByteArray): BaseObject {
        val rawUint8Ctor = getRawUint8ArrayCtor(global)
        val wrappedU8Ctor = global.get("Uint8Array", Scopable.OR_NULL) as? BaseFunction
        val abCtor = global.get("ArrayBuffer", Scopable.OR_NULL) as? BaseFunction
        val abObj = if (abCtor != null) {
            createArrayBufferWrappingBytes(global, abCtor, rawUint8Ctor, bytes)
        } else {
            null
        }
        val inst = Uint8Array.Instance(global, rawUint8Ctor, bytes)
        if (wrappedU8Ctor != null) {
            inst.setPrototypeOf(wrappedU8Ctor.prototype())
        }
        if (abObj != null && abCtor != null) {
            inst.setHidden("__sourceBuffer", abObj)
            attachTypedArrayMethods(
                global = global,
                ctor = wrappedU8Ctor ?: rawUint8Ctor ?: abCtor,
                abCtor = abCtor,
                rawUint8Ctor = rawUint8Ctor,
                inst = inst,
                name = "Uint8Array",
                backing = bytes,
                byteOffset = 0,
                elemCount = bytes.size
            )
        }
        return inst
    }

    private fun createArrayBufferWrappingBytes(
        global: Global,
        abCtor: BaseFunction,
        rawUint8Ctor: Uint8Array?,
        backing: ByteArray
    ): ArrayBuffer.Instance {
        val abInst = ArrayBuffer.Instance(global, null, backing)
        abInst.setPrototypeOf(abCtor.prototype())
        abInst.setHidden("byteLength", global.wrap(backing.size.toDouble()))
        abInst.setHidden("__bytes", Uint8Array.Instance(global, rawUint8Ctor, backing))
        abInst.setHidden("slice", fn(global, "slice") { _, args ->
            val byteLen = backing.size
            val start = (args.getOrNull(0)?.takeIf { it !== Undefined }?.toInt() ?: 0)
                .let { if (it < 0) byteLen + it else it }.coerceIn(0, byteLen)
            val end = (args.getOrNull(1)?.takeIf { it !== Undefined }?.toInt() ?: byteLen)
                .let { if (it < 0) byteLen + it else it }.coerceIn(start, byteLen)
            val sub = backing.copyOfRange(start, end)
            createArrayBufferWrappingBytes(global, abCtor, rawUint8Ctor, sub)
        })
        return abInst
    }

    private class SharedUint8ArrayView(
        global: Global,
        ctor: Uint8Array?,
        abBacking: ArrayBuffer.Instance,
        byteOffset: Int,
        elemCount: Int
    ) : Uint8Array.Instance(global, ctor, null, abBacking, byteOffset, elemCount) {
        override fun put0(index: Int, obj: BaseObject?) {
            val backing = bufferBacking ?: return
            if (!backing.isDetached) {
                val v = (obj?.toDouble()?.toLong() ?: 0L).toByte()
                backing.writeByte(bufferByteOffset + index, v)
            }
        }
    }

    private class SharedUint16ArrayView(
        global: Global,
        ctor: Uint16Array?,
        abBacking: ArrayBuffer.Instance,
        byteOffset: Int,
        elemCount: Int
    ) : Uint16Array.Instance(global, ctor, null, abBacking, byteOffset, elemCount) {
        override fun put0(index: Int, obj: BaseObject?) {
            val backing = bufferBacking ?: return
            if (!backing.isDetached) {
                val v = (obj?.toDouble()?.toLong() ?: 0L).toShort()
                backing.writeI16LE(bufferByteOffset + index * 2, v)
            }
        }
    }

    private class SharedUint32ArrayView(
        global: Global,
        ctor: Uint32Array?,
        abBacking: ArrayBuffer.Instance,
        byteOffset: Int,
        elemCount: Int
    ) : Uint32Array.Instance(global, ctor, null, abBacking, byteOffset, elemCount) {
        override fun put0(index: Int, obj: BaseObject?) {
            val backing = bufferBacking ?: return
            if (!backing.isDetached) {
                val v = (obj?.toDouble()?.toLong() ?: 0L).toInt()
                backing.writeI32LE(bufferByteOffset + index * 4, v)
            }
        }
    }

    private class SharedTypedArrayView(
        global: Global,
        ctor: BaseFunction,
        private val sourceBuffer: BaseObject,
        private val backing: ByteArray,
        private val byteOffset: Int,
        private val elemCount: Int,
        private val typedName: String,
        private val bpe: Int
    ) : AbstractArray<ByteArray?>(global, ctor, false, null) {
        init {
            actualLength = elemCount
        }

        override fun currentLength(): Int = elemCount
        override fun storageSize(): Int = elemCount
        override fun copy(source: ByteArray?, dest: ByteArray?, len: Int) {
            if (source != null && dest != null) source.copyInto(dest, 0, 0, len)
        }
        override fun createStorage(len: Int): ByteArray = ByteArray(len)
        override fun releaseStorage(storage: ByteArray?) {}

        override fun get0(index: Int): BaseObject {
            val g = global ?: Global(null)
            return readTypedElementFromBytes(g, typedName, backing, byteOffset + index * bpe)
        }

        override fun put0(index: Int, obj: BaseObject?) {
            writeTypedElementToBytes(typedName, backing, byteOffset + index * bpe, obj)
        }

        override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
            val g = global ?: Global(null)
            return when (key) {
                "buffer" -> sourceBuffer
                "byteOffset" -> g.wrap(byteOffset.toDouble())
                "byteLength" -> g.wrap((elemCount * bpe).toDouble())
                "BYTES_PER_ELEMENT" -> g.wrap(bpe.toDouble())
                else -> super.get(key, _this, or)
            }
        }
    }

    private fun typedArrayBpe(name: String): Int = when (name) {
        "Int16Array", "Uint16Array" -> 2
        "Uint32Array", "Int32Array", "Float32Array" -> 4
        "Float64Array" -> 8
        else -> 1
    }

    private fun readTypedElementFromBytes(global: Global, typedName: String, backing: ByteArray, off: Int): BaseObject {
        val numVal: Double = when (typedName) {
            "Int8Array" -> backing[off].toDouble()
            "Uint8Array", "Uint8ClampedArray" -> (backing[off].toInt() and 0xFF).toDouble()
            "Int16Array" -> ((backing[off].toInt() and 0xFF) or (backing[off + 1].toInt() shl 8)).toDouble()
            "Uint16Array" -> ((backing[off].toInt() and 0xFF) or ((backing[off + 1].toInt() and 0xFF) shl 8)).toDouble()
            "Int32Array" -> (
                (backing[off].toInt() and 0xFF) or
                    ((backing[off + 1].toInt() and 0xFF) shl 8) or
                    ((backing[off + 2].toInt() and 0xFF) shl 16) or
                    (backing[off + 3].toInt() shl 24)
                ).toDouble()
            "Uint32Array" -> (
                (backing[off].toInt() and 0xFF).toLong() or
                    ((backing[off + 1].toInt() and 0xFF).toLong() shl 8) or
                    ((backing[off + 2].toInt() and 0xFF).toLong() shl 16) or
                    ((backing[off + 3].toInt() and 0xFF).toLong() shl 24)
                ).toDouble()
            "Float32Array" -> {
                val bits = (backing[off].toInt() and 0xFF) or
                    ((backing[off + 1].toInt() and 0xFF) shl 8) or
                    ((backing[off + 2].toInt() and 0xFF) shl 16) or
                    ((backing[off + 3].toInt() and 0xFF) shl 24)
                Float.fromBits(bits).toDouble()
            }
            "Float64Array" -> {
                var bits = 0L
                for (b in 0 until 8) bits = bits or ((backing[off + b].toLong() and 0xFFL) shl (b * 8))
                Double.fromBits(bits)
            }
            else -> 0.0
        }
        return global.wrap(numVal)
    }

    private fun writeTypedElementToBytes(typedName: String, backing: ByteArray, off: Int, value: BaseObject?) {
        val d = value?.toDouble() ?: 0.0
        when (typedName) {
            "Int8Array", "Uint8Array" -> {
                backing[off] = (if (d.isNaN() || d.isInfinite()) 0L else d.toLong()).toByte()
            }
            "Uint8ClampedArray" -> {
                val clamped = when {
                    d.isNaN() || d <= 0.0 -> 0
                    d >= 255.0 -> 255
                    else -> kotlin.math.round(d).toInt().coerceIn(0, 255)
                }
                backing[off] = clamped.toByte()
            }
            "Int16Array", "Uint16Array" -> {
                val v = (if (d.isNaN() || d.isInfinite()) 0L else d.toLong()).toInt()
                backing[off] = (v and 0xFF).toByte()
                backing[off + 1] = ((v ushr 8) and 0xFF).toByte()
            }
            "Int32Array", "Uint32Array" -> {
                val v = (if (d.isNaN() || d.isInfinite()) 0L else d.toLong()).toInt()
                backing[off] = (v and 0xFF).toByte()
                backing[off + 1] = ((v ushr 8) and 0xFF).toByte()
                backing[off + 2] = ((v ushr 16) and 0xFF).toByte()
                backing[off + 3] = ((v ushr 24) and 0xFF).toByte()
            }
            "Float32Array" -> {
                val bits = d.toFloat().toRawBits()
                backing[off] = (bits and 0xFF).toByte()
                backing[off + 1] = ((bits ushr 8) and 0xFF).toByte()
                backing[off + 2] = ((bits ushr 16) and 0xFF).toByte()
                backing[off + 3] = ((bits ushr 24) and 0xFF).toByte()
            }
            "Float64Array" -> {
                val bits = d.toRawBits()
                for (b in 0 until 8) {
                    backing[off + b] = ((bits ushr (b * 8)) and 0xFFL).toByte()
                }
            }
        }
    }

    private fun installArrayBufferAndTypedArrayHelpers(global: Global) {
        val rawUint8Ctor = global.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
        val rawClampedCtor = global.get("Uint8ClampedArray", Scopable.OR_NULL) as? Uint8ClampedArray
        if (rawUint8Ctor != null) global.setHidden(RAW_UINT8_CTOR_KEY, rawUint8Ctor)
        if (rawClampedCtor != null) global.setHidden(RAW_UINT8_CLAMPED_CTOR_KEY, rawClampedCtor)

        val rawConstructors = LinkedHashMap<String, AbstractFunction>()
        for (typedName in listOf("Uint8Array", "Uint8ClampedArray", "Int8Array", "Uint16Array", "Int16Array", "Uint32Array", "Int32Array", "Float32Array", "Float64Array")) {
            val baseCtor = global.get(typedName, Scopable.OR_NULL) as? AbstractFunction
            if (baseCtor != null) rawConstructors[typedName] = baseCtor
        }

        fun makeBufferCtor(ctorName: String): AbstractFunction = object : AbstractFunction(global) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val byteLen = params.getOrNull(0)?.takeIf { it !== Undefined }?.toInt() ?: 0
                if (byteLen < 0) {
                    throw JSError.JavaException("RangeError", "Invalid array buffer length: $byteLen")
                }
                return createArrayBufferWrappingBytes(global, this, rawUint8Ctor, ByteArray(byteLen))
            }
            override fun name(): String = ctorName
        }
        val abCtor = makeBufferCtor("ArrayBuffer")
        val sabCtor = makeBufferCtor("SharedArrayBuffer")
        abCtor.setHidden("isView", fn(global, "isView") { _, args ->
            val arg = args.getOrNull(0)
            val isView = arg != null && arg !== Undefined && arg !== Null && (
                (arg is AbstractArray<*> && arg !is GenericArray) ||
                    arg.get("__isDataView", Scopable.OR_NULL)?.toBool() == true ||
                    arg.get("__isTypedArrayView", Scopable.OR_NULL)?.toBool() == true
                )
            global.wrap(isView)
        })
        global.setHidden("ArrayBuffer", abCtor)
        global.setHidden("SharedArrayBuffer", sabCtor)

        val dataViewCtor = object : AbstractFunction(global) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val buf = params.getOrNull(0)
                    ?: throw JSError.JavaException("TypeError", "First argument to DataView constructor must be an ArrayBuffer")
                val rawBytes = (buf as? ArrayBuffer.Instance)?.bytes
                    ?: (buf.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage
                    ?: throw JSError.JavaException("TypeError", "First argument to DataView constructor must be an ArrayBuffer")
                val rawOffset = params.getOrNull(1)?.takeIf { it !== Undefined }?.toInt() ?: 0
                if (rawOffset < 0 || rawOffset > rawBytes.size) {
                    throw JSError.JavaException("RangeError", "Start offset $rawOffset is outside the bounds of the buffer")
                }
                val rawLen = params.getOrNull(2)?.takeIf { it !== Undefined }?.toInt() ?: (rawBytes.size - rawOffset)
                if (rawLen < 0 || rawOffset + rawLen > rawBytes.size) {
                    throw JSError.JavaException("RangeError", "Invalid DataView length")
                }
                val byteOffset = rawOffset
                val byteLength = rawLen

                val inst = GenericObject(this, global)
                inst.setHidden("__isDataView", global.wrap(true))
                inst.setHidden("__sourceBuffer", buf)
                inst.setHidden("buffer", buf)
                inst.setHidden("byteOffset", global.wrap(byteOffset.toDouble()))
                inst.setHidden("byteLength", global.wrap(byteLength.toDouble()))

                fun writeBytesBE(off: Int, count: Int, v: Long) {
                    val base = byteOffset + off
                    if (off < 0 || base < byteOffset || base + count > byteOffset + byteLength) throw JSError.JavaException("RangeError", "Offset is outside the bounds of the DataView")
                    for (i in 0 until count) {
                        rawBytes[base + i] = ((v ushr ((count - 1 - i) * 8)) and 0xFFL).toByte()
                    }
                }
                fun writeBytesLE(off: Int, count: Int, v: Long) {
                    val base = byteOffset + off
                    if (off < 0 || base < byteOffset || base + count > byteOffset + byteLength) throw JSError.JavaException("RangeError", "Offset is outside the bounds of the DataView")
                    for (i in 0 until count) {
                        rawBytes[base + i] = ((v ushr (i * 8)) and 0xFFL).toByte()
                    }
                }
                fun readBytesBE(off: Int, count: Int): Long {
                    val base = byteOffset + off
                    if (off < 0 || base < byteOffset || base + count > byteOffset + byteLength) throw JSError.JavaException("RangeError", "Offset is outside the bounds of the DataView")
                    var out = 0L
                    for (i in 0 until count) {
                        out = (out shl 8) or (rawBytes[base + i].toLong() and 0xFFL)
                    }
                    return out
                }
                fun readBytesLE(off: Int, count: Int): Long {
                    val base = byteOffset + off
                    if (off < 0 || base < byteOffset || base + count > byteOffset + byteLength) throw JSError.JavaException("RangeError", "Offset is outside the bounds of the DataView")
                    var out = 0L
                    for (i in 0 until count) {
                        out = out or ((rawBytes[base + i].toLong() and 0xFFL) shl (i * 8))
                    }
                    return out
                }

                inst.setHidden("getUint8", fn(global, "getUint8") { _, p ->
                    val off = p.getOrNull(0)?.toInt() ?: 0
                    global.wrap((readBytesBE(off, 1) and 0xFFL).toDouble())
                })
                inst.setHidden("getInt8", fn(global, "getInt8") { _, p ->
                    val off = p.getOrNull(0)?.toInt() ?: 0
                    global.wrap(readBytesBE(off, 1).toByte().toDouble())
                })
                inst.setHidden("setUint8", fn(global, "setUint8") { _, p ->
                    writeBytesBE(p.getOrNull(0)?.toInt() ?: 0, 1, p.getOrNull(1)?.toDouble()?.toLong() ?: 0L)
                    Undefined
                })
                inst.setHidden("setInt8", inst.get("setUint8"))
                inst.setHidden("getUint16", fn(global, "getUint16") { _, p ->
                    val off = p.getOrNull(0)?.toInt() ?: 0
                    val le = p.getOrNull(1)?.toBool() == true
                    val v = if (le) readBytesLE(off, 2) else readBytesBE(off, 2)
                    global.wrap((v and 0xFFFFL).toDouble())
                })
                inst.setHidden("getInt16", fn(global, "getInt16") { _, p ->
                    val off = p.getOrNull(0)?.toInt() ?: 0
                    val le = p.getOrNull(1)?.toBool() == true
                    val v = if (le) readBytesLE(off, 2) else readBytesBE(off, 2)
                    global.wrap(v.toShort().toDouble())
                })
                inst.setHidden("setUint16", fn(global, "setUint16") { _, p ->
                    val off = p.getOrNull(0)?.toInt() ?: 0
                    val v = p.getOrNull(1)?.toDouble()?.toLong() ?: 0L
                    val le = p.getOrNull(2)?.toBool() == true
                    if (le) writeBytesLE(off, 2, v) else writeBytesBE(off, 2, v)
                    Undefined
                })
                inst.setHidden("setInt16", inst.get("setUint16"))
                inst.setHidden("getUint32", fn(global, "getUint32") { _, p ->
                    val off = p.getOrNull(0)?.toInt() ?: 0
                    val le = p.getOrNull(1)?.toBool() == true
                    val v = if (le) readBytesLE(off, 4) else readBytesBE(off, 4)
                    global.wrap((v and 0xFFFFFFFFL).toDouble())
                })
                inst.setHidden("getInt32", fn(global, "getInt32") { _, p ->
                    val off = p.getOrNull(0)?.toInt() ?: 0
                    val le = p.getOrNull(1)?.toBool() == true
                    val v = if (le) readBytesLE(off, 4) else readBytesBE(off, 4)
                    global.wrap(v.toInt().toDouble())
                })
                inst.setHidden("setUint32", fn(global, "setUint32") { _, p ->
                    val off = p.getOrNull(0)?.toInt() ?: 0
                    val v = p.getOrNull(1)?.toDouble()?.toLong() ?: 0L
                    val le = p.getOrNull(2)?.toBool() == true
                    if (le) writeBytesLE(off, 4, v) else writeBytesBE(off, 4, v)
                    Undefined
                })
                inst.setHidden("setInt32", inst.get("setUint32"))
                inst.setHidden("getFloat32", fn(global, "getFloat32") { _, p ->
                    val off = p.getOrNull(0)?.toInt() ?: 0
                    val le = p.getOrNull(1)?.toBool() == true
                    val bits = (if (le) readBytesLE(off, 4) else readBytesBE(off, 4)).toInt()
                    global.wrap(Float.fromBits(bits).toDouble())
                })
                inst.setHidden("setFloat32", fn(global, "setFloat32") { _, p ->
                    val off = p.getOrNull(0)?.toInt() ?: 0
                    val f = p.getOrNull(1)?.toFloat() ?: 0f
                    val le = p.getOrNull(2)?.toBool() == true
                    val bits = f.toRawBits().toLong() and 0xFFFFFFFFL
                    if (le) writeBytesLE(off, 4, bits) else writeBytesBE(off, 4, bits)
                    Undefined
                })
                inst.setHidden("getFloat64", fn(global, "getFloat64") { _, p ->
                    val off = p.getOrNull(0)?.toInt() ?: 0
                    val le = p.getOrNull(1)?.toBool() == true
                    val bits = if (le) readBytesLE(off, 8) else readBytesBE(off, 8)
                    global.wrap(Double.fromBits(bits))
                })
                inst.setHidden("setFloat64", fn(global, "setFloat64") { _, p ->
                    val off = p.getOrNull(0)?.toInt() ?: 0
                    val d = p.getOrNull(1)?.toDouble() ?: 0.0
                    val le = p.getOrNull(2)?.toBool() == true
                    val bits = d.toRawBits()
                    if (le) writeBytesLE(off, 8, bits) else writeBytesBE(off, 8, bits)
                    Undefined
                })
                return inst
            }
            override fun name(): String = "DataView"
        }
        global.setHidden("DataView", dataViewCtor)

        fun createTypedArrayViewInstance(
            typedName: String,
            wrappedCtor: BaseFunction,
            baseCtor: AbstractFunction,
            bpe: Int,
            abObj: GenericObject,
            backing: ByteArray,
            byteOffset: Int,
            elemCount: Int
        ): GenericObject {
            val inst: GenericObject = if (typedName == "Uint8Array" && byteOffset == 0 && elemCount == backing.size) {
                Uint8Array.Instance(global, rawUint8Ctor, backing)
            } else if (typedName == "Uint8ClampedArray" && byteOffset == 0 && elemCount == backing.size) {
                Uint8ClampedArray.Instance(global, rawClampedCtor, backing)
            } else if (abObj is ArrayBuffer.Instance) {
                when (typedName) {
                    "Uint8Array" -> SharedUint8ArrayView(global, rawUint8Ctor, abObj, byteOffset, elemCount)
                    "Uint8ClampedArray" -> Uint8ClampedArray.Instance(global, rawClampedCtor, null, abObj, byteOffset, elemCount)
                    "Int8Array" -> Int8Array.Instance(global, baseCtor as? Int8Array, null, abObj, byteOffset, elemCount)
                    "Uint16Array" -> SharedUint16ArrayView(global, baseCtor as? Uint16Array, abObj, byteOffset, elemCount)
                    "Int16Array" -> Int16Array.Instance(global, baseCtor as? Int16Array, null, abObj, byteOffset, elemCount)
                    "Uint32Array" -> SharedUint32ArrayView(global, baseCtor as? Uint32Array, abObj, byteOffset, elemCount)
                    "Int32Array" -> Int32Array.Instance(global, baseCtor as? Int32Array, null, abObj, byteOffset, elemCount)
                    "Float32Array" -> Float32Array.Instance(global, baseCtor as? Float32Array, null, abObj, byteOffset, elemCount)
                    "Float64Array" -> Float64Array.Instance(global, baseCtor as? Float64Array, null, abObj, byteOffset, elemCount)
                    else -> SharedTypedArrayView(global, wrappedCtor, abObj, backing, byteOffset, elemCount, typedName, bpe)
                }
            } else {
                SharedTypedArrayView(global, wrappedCtor, abObj, backing, byteOffset, elemCount, typedName, bpe)
            }
            inst.setPrototypeOf(wrappedCtor.prototype())
            inst.setHidden("__sourceBuffer", abObj)
            inst.setHidden("__isTypedArrayView", global.wrap(true))
            attachTypedArrayMethods(global, wrappedCtor, abCtor, rawUint8Ctor, inst, typedName, backing, byteOffset, elemCount)
            return inst
        }

        // Wrap TypedArrays to support Array literals, ArrayBuffer, shared views, .buffer, .subarray(), .slice(), and .set()
        for ((typedName, baseCtor) in rawConstructors) {
            val bpe = typedArrayBpe(typedName)
            val wrapped = object : AbstractFunction(global) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
                override fun construct(vararg params: BaseObject): BaseObject {
                    val arg0 = params.getOrNull(0)
                    val isBufferArg = arg0 != null && (
                        arg0 is ArrayBuffer.Instance ||
                            (arg0.get("__bytes", Scopable.OR_NULL) != null && arg0.get("byteLength", Scopable.OR_NULL) != null)
                        )
                    if (isBufferArg && arg0 != null) {
                        val uBytes = (arg0 as? ArrayBuffer.Instance)?.bytes
                            ?: (arg0.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage
                            ?: ByteArray(0)
                        val byteOffset = params.getOrNull(1)?.takeIf { it !== Undefined }?.toInt() ?: 0
                        if (byteOffset < 0 || byteOffset % bpe != 0 || byteOffset > uBytes.size) {
                            throw JSError.JavaException("RangeError", "Invalid TypedArray byteOffset $byteOffset for buffer of length ${uBytes.size}")
                        }
                        val lenArg = params.getOrNull(2)?.takeIf { it !== Undefined }
                        val elemCount = if (lenArg != null) {
                            val reqLen = lenArg.toInt()
                            if (reqLen < 0 || byteOffset.toLong() + reqLen.toLong() * bpe > uBytes.size.toLong()) {
                                throw JSError.JavaException("RangeError", "Invalid TypedArray length $reqLen")
                            }
                            reqLen
                        } else {
                            val rem = uBytes.size - byteOffset
                            if (rem % bpe != 0) {
                                throw JSError.JavaException("RangeError", "Buffer byteLength ($rem) must be a multiple of $bpe")
                            }
                            rem / bpe
                        }
                        val abObj = arg0 as? GenericObject
                            ?: createArrayBufferWrappingBytes(global, abCtor, rawUint8Ctor, uBytes)
                        return createTypedArrayViewInstance(typedName, this, baseCtor, bpe, abObj, uBytes, byteOffset, elemCount)
                    }

                    if (arg0 is GenericArray || arg0 is AbstractArray<*>) {
                        val len = arg0.get("length").toInt().coerceAtLeast(0)
                        val backing = ByteArray(len * bpe)
                        val abObj = createArrayBufferWrappingBytes(global, abCtor, rawUint8Ctor, backing)
                        val inst = createTypedArrayViewInstance(typedName, this, baseCtor, bpe, abObj, backing, 0, len)
                        for (i in 0 until len) {
                            writeTypedElementToBytes(typedName, backing, i * bpe, arg0.get(i))
                        }
                        return inst
                    }

                    if (arg0 != null && arg0 !== Undefined && arg0 !== Null && arg0 is GenericObject) {
                        val lenProp = arg0.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                        if (lenProp != null) {
                            val len = lenProp.toInt().coerceAtLeast(0)
                            val backing = ByteArray(len * bpe)
                            val abObj = createArrayBufferWrappingBytes(global, abCtor, rawUint8Ctor, backing)
                            val inst = createTypedArrayViewInstance(typedName, this, baseCtor, bpe, abObj, backing, 0, len)
                            for (i in 0 until len) {
                                writeTypedElementToBytes(typedName, backing, i * bpe, arg0.get(i))
                            }
                            return inst
                        }
                        val iterated = consumeIterable(global, arg0)
                        if (iterated != null) {
                            val len = iterated.size
                            val backing = ByteArray(len * bpe)
                            val abObj = createArrayBufferWrappingBytes(global, abCtor, rawUint8Ctor, backing)
                            val inst = createTypedArrayViewInstance(typedName, this, baseCtor, bpe, abObj, backing, 0, len)
                            for (i in 0 until len) {
                                writeTypedElementToBytes(typedName, backing, i * bpe, iterated[i])
                            }
                            return inst
                        }
                    }

                    val elemCount = (arg0?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0)
                    if (elemCount < 0) {
                        throw JSError.JavaException("RangeError", "Invalid TypedArray length: $elemCount")
                    }
                    val backing = ByteArray(elemCount * bpe)
                    val abObj = createArrayBufferWrappingBytes(global, abCtor, rawUint8Ctor, backing)
                    return createTypedArrayViewInstance(typedName, this, baseCtor, bpe, abObj, backing, 0, elemCount)
                }
                override fun name(): String = typedName
            }
            val fromFn = fn(global, "from") { _, p ->
                val src = p.getOrNull(0) ?: return@fn wrapped.construct(global.Zero)
                val mapFn = p.getOrNull(1)?.takeIf { it !== Undefined } as? BaseFunction
                val thisArg = p.getOrNull(2) ?: Undefined
                val items = if (src is GenericArray || src is AbstractArray<*>) {
                    val len = src.get("length").toInt().coerceAtLeast(0)
                    List(len) { i -> src.get(i) }
                } else {
                    consumeIterable(global, src) ?: run {
                        val len = src.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()?.coerceAtLeast(0) ?: 0
                        List(len) { i -> src.get(i) }
                    }
                }
                val arr = wrapped.construct(global.wrap(items.size.toDouble()))
                for (i in items.indices) {
                    val v = if (mapFn != null) mapFn.call(thisArg, items[i], global.wrap(i.toDouble())) else items[i]
                    arr.set(i, v)
                }
                arr
            }
            baseCtor.setHidden("from", fromFn)
            wrapped.setHidden("from", fromFn)
            wrapped.setHidden("BYTES_PER_ELEMENT", global.wrap(bpe.toDouble()))
            wrapped.setPrototype(baseCtor.prototype())
            (wrapped.prototype() as? GenericObject)?.let { proto ->
                proto.setHidden("constructor", wrapped)
                proto.set(global.Symbol.iteratorSymbol, fn(global, "[Symbol.iterator]") { _this, _ ->
                    val len = _this.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toInt()?.coerceAtLeast(0) ?: 0
                    val iter = GenericObject(global)
                    var cursor = 0
                    iter.setHidden("next", fn(global, "next") { _, _ ->
                        val step = GenericObject(global)
                        if (cursor < len) {
                            step.set("value", _this.get(cursor++))
                            step.set("done", global.wrap(false))
                        } else {
                            step.set("value", Undefined)
                            step.set("done", global.wrap(true))
                        }
                        step
                    })
                    iter.set(global.Symbol.iteratorSymbol, fn(global, "[Symbol.iterator]") { selfIter, _ -> selfIter })
                    iter
                })
            }
            global.setHidden(typedName, wrapped)
        }
    }

    private fun attachTypedArrayMethods(
        global: Global,
        ctor: BaseFunction,
        abCtor: BaseFunction,
        rawUint8Ctor: Uint8Array?,
        inst: GenericObject,
        name: String,
        backing: ByteArray,
        byteOffset: Int,
        elemCount: Int
    ) {
        val bpe = typedArrayBpe(name)
        val persistentBuf = (inst.get("__sourceBuffer", Scopable.OR_NULL) as? GenericObject)
            ?: createArrayBufferWrappingBytes(global, abCtor, rawUint8Ctor, backing).also {
                inst.setHidden("__sourceBuffer", it)
            }
        inst.setHidden("BYTES_PER_ELEMENT", global.wrap(bpe.toDouble()))
        inst.setHidden("byteLength", global.wrap((elemCount * bpe).toDouble()))
        inst.setHidden("byteOffset", global.wrap(byteOffset.toDouble()))
        inst.defineProperty("buffer", fn(global, "get_buffer") { _, _ -> persistentBuf }, global.NOOP)
        inst.setHidden("subarray", fn(global, "subarray") { _this, args ->
            val l = _this.get("length").toInt().coerceAtLeast(0)
            val begin = (args.getOrNull(0)?.takeIf { it !== Undefined }?.toInt() ?: 0)
                .let { if (it < 0) l + it else it }.coerceIn(0, l)
            val end = (args.getOrNull(1)?.takeIf { it !== Undefined }?.toInt() ?: l)
                .let { if (it < 0) l + it else it }.coerceIn(begin, l)
            val subCount = (end - begin).coerceAtLeast(0)
            val curOffset = _this.get("byteOffset", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toInt() ?: byteOffset
            val srcBuf = _this.get("__sourceBuffer", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                ?: _this.get("buffer", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                ?: persistentBuf
            ctor.construct(srcBuf, global.wrap((curOffset + begin * bpe).toDouble()), global.wrap(subCount.toDouble()))
        })
        inst.setHidden("slice", fn(global, "slice") { _this, args ->
            val l = _this.get("length").toInt().coerceAtLeast(0)
            val begin = (args.getOrNull(0)?.takeIf { it !== Undefined }?.toInt() ?: 0)
                .let { if (it < 0) l + it else it }.coerceIn(0, l)
            val end = (args.getOrNull(1)?.takeIf { it !== Undefined }?.toInt() ?: l)
                .let { if (it < 0) l + it else it }.coerceIn(begin, l)
            val sliceCount = (end - begin).coerceAtLeast(0)
            val out = ctor.construct(global.wrap(sliceCount.toDouble()))
            for (i in 0 until sliceCount) {
                out.set(i, _this.get(begin + i))
            }
            out
        })
        inst.setHidden("set", fn(global, "set") { _this, args ->
            val src = args.getOrNull(0) ?: return@fn Undefined
            val offset = args.getOrNull(1)?.takeIf { it !== Undefined }?.toInt() ?: 0
            if (offset < 0) {
                throw JSError.JavaException("RangeError", "offset is out of bounds")
            }
            val sl = src.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()?.coerceAtLeast(0) ?: 0
            val dl = _this.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()?.coerceAtLeast(0) ?: 0
            if (offset.toLong() + sl.toLong() > dl.toLong()) {
                throw JSError.JavaException("RangeError", "Source is too large")
            }
            val snapshot = Array<BaseObject>(sl) { i -> src.get(i) }
            for (i in 0 until sl) {
                _this.set(offset + i, snapshot[i])
            }
            Undefined
        })
    }

    private fun isPrimitiveJsValue(v: BaseObject?): Boolean =
        v == null || v === Undefined || v === Null || v is JSBoolean.Instance || v is JSNumber.Instance || v is JSString.Instance

    private fun installWeakCollectionsProxyAndReflect(global: Global) {
        // WeakMap
        val weakMapCtor = object : AbstractFunction(global) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val entries = HashMap<IdentityKey, BaseObject>()
                val inst = GenericObject(this, global)
                inst.setHidden("set", fn(global, "set") { _, args ->
                    val k = args.getOrNull(0)
                    if (isPrimitiveJsValue(k)) {
                        throw JSError.JavaException("TypeError", "Invalid value used as weak map key")
                    }
                    val v = args.getOrNull(1) ?: Undefined
                    entries[IdentityKey(k!!)] = v
                    inst
                })
                inst.setHidden("get", fn(global, "get") { _, args ->
                    val k = args.getOrNull(0)
                    if (isPrimitiveJsValue(k)) Undefined else (entries[IdentityKey(k!!)] ?: Undefined)
                })
                inst.setHidden("has", fn(global, "has") { _, args ->
                    val k = args.getOrNull(0)
                    global.wrap(!isPrimitiveJsValue(k) && entries.containsKey(IdentityKey(k!!)))
                })
                inst.setHidden("delete", fn(global, "delete") { _, args ->
                    val k = args.getOrNull(0)
                    global.wrap(!isPrimitiveJsValue(k) && entries.remove(IdentityKey(k!!)) != null)
                })
                val initArg = params.getOrNull(0)
                if (initArg != null && initArg !== Undefined && initArg !== Null) {
                    val len = initArg.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toInt() ?: 0
                    val setFn = inst.get("set") as BaseFunction
                    for (i in 0 until len) {
                        val pair = initArg.get(i)
                        setFn.call(inst, pair.get(0), pair.get(1))
                    }
                }
                return inst
            }
            override fun name(): String = "WeakMap"
        }
        global.setHidden("WeakMap", weakMapCtor)

        // WeakSet
        val weakSetCtor = object : AbstractFunction(global) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val items = HashMap<IdentityKey, Unit>()
                val inst = GenericObject(this, global)
                inst.setHidden("add", fn(global, "add") { _, args ->
                    val v = args.getOrNull(0)
                    if (isPrimitiveJsValue(v)) {
                        throw JSError.JavaException("TypeError", "Invalid value used in weak set")
                    }
                    items[IdentityKey(v!!)] = Unit
                    inst
                })
                inst.setHidden("has", fn(global, "has") { _, args ->
                    val v = args.getOrNull(0)
                    global.wrap(!isPrimitiveJsValue(v) && items.containsKey(IdentityKey(v!!)))
                })
                inst.setHidden("delete", fn(global, "delete") { _, args ->
                    val v = args.getOrNull(0)
                    global.wrap(!isPrimitiveJsValue(v) && items.remove(IdentityKey(v!!)) != null)
                })
                val initArg = params.getOrNull(0)
                if (initArg != null && initArg !== Undefined && initArg !== Null) {
                    val len = initArg.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toInt() ?: 0
                    val addFn = inst.get("add") as BaseFunction
                    for (i in 0 until len) {
                        addFn.call(inst, initArg.get(i))
                    }
                }
                return inst
            }
            override fun name(): String = "WeakSet"
        }
        global.setHidden("WeakSet", weakSetCtor)

        // Reflect
        val reflectObj = GenericObject(global).apply {
            setHidden("get", fn(global, "get") { _, args ->
                val target = args.getOrNull(0) ?: throw JSError.JavaException("TypeError", "Reflect.get called on non-object")
                val prop = args.getOrNull(1)?.toString().orEmpty()
                val receiver = args.getOrNull(2)?.takeIf { it !== Undefined } ?: target
                target.get(prop, receiver, Scopable.OR_NULL) ?: Undefined
            })
            setHidden("set", fn(global, "set") { _, args ->
                val target = args.getOrNull(0) ?: throw JSError.JavaException("TypeError", "Reflect.set called on non-object")
                val prop = args.getOrNull(1)?.toString().orEmpty()
                val value = args.getOrNull(2) ?: Undefined
                val receiver = args.getOrNull(3)?.takeIf { it !== Undefined } ?: target
                target.set(prop, value, receiver)
                global.wrap(true)
            })
            setHidden("has", fn(global, "has") { _, args ->
                val target = args.getOrNull(0) ?: throw JSError.JavaException("TypeError", "Reflect.has called on non-object")
                val prop = args.getOrNull(1)?.toString().orEmpty()
                global.wrap(target.`in`(prop))
            })
            setHidden("deleteProperty", fn(global, "deleteProperty") { _, args ->
                val target = args.getOrNull(0) ?: throw JSError.JavaException("TypeError", "Reflect.deleteProperty called on non-object")
                val prop = args.getOrNull(1)?.toString().orEmpty()
                global.wrap(target.deleteProperty(prop))
            })
            setHidden("apply", fn(global, "apply") { _, args ->
                val targetFn = args.getOrNull(0) as? BaseFunction
                    ?: throw JSError.JavaException("TypeError", "Reflect.apply target is not callable")
                val thisArg = args.getOrNull(1) ?: Undefined
                val argList = args.getOrNull(2)
                val len = if (argList != null && argList !== Undefined && argList !== Null) {
                    argList.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toInt() ?: 0
                } else 0
                val callArgs = Array<BaseObject>(len) { i -> argList!!.get(i) }
                targetFn.call(thisArg, *callArgs)
            })
            setHidden("construct", fn(global, "construct") { _, args ->
                val targetCtor = args.getOrNull(0) as? BaseFunction
                    ?: throw JSError.JavaException("TypeError", "Reflect.construct target is not a constructor")
                val argList = args.getOrNull(1)
                val len = if (argList != null && argList !== Undefined && argList !== Null) {
                    argList.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toInt() ?: 0
                } else 0
                val callArgs = Array<BaseObject>(len) { i -> argList!!.get(i) }
                val rawNewTarget = args.getOrNull(2)
                if (rawNewTarget != null && rawNewTarget !== Undefined) {
                    val newTarget = rawNewTarget as? BaseFunction
                        ?: throw JSError.JavaException("TypeError", "Reflect.construct newTarget is not a constructor")
                    if (newTarget !== targetCtor) {
                        val newTargetProto = newTarget.get("prototype", Scopable.OR_NULL)
                            ?.takeIf { !isPrimitiveJsValue(it) && it !is Symbol.Instance }
                            ?: global.Object.prototype()
                        val instance = GenericObject(newTargetProto, global)
                        instance.setHidden("__njs_reflect_new_target", newTarget)
                        val result = try {
                            NjsDynamoRuntimeHooks.invokeWithNewTarget(targetCtor, instance, newTarget, callArgs)
                        } finally {
                            instance.deleteProperty("__njs_reflect_new_target")
                        }
                        return@fn if (!isPrimitiveJsValue(result) && result !is Symbol.Instance) result else instance
                    }
                }
                targetCtor.construct(*callArgs)
            })
            setHidden("ownKeys", fn(global, "ownKeys") { _, args ->
                val target = args.getOrNull(0) ?: throw JSError.JavaException("TypeError", "Reflect.ownKeys called on non-object")
                val strKeys = target.ownPropertyNames().map { global.wrap(it) as BaseObject? }
                val symKeys = target.ownSymbols().map { it as BaseObject? }
                GenericArray(global, global.Array, (strKeys + symKeys).toTypedArray())
            })
            setHidden("getPrototypeOf", fn(global, "getPrototypeOf") { _, args ->
                val target = args.getOrNull(0) ?: throw JSError.JavaException("TypeError", "Reflect.getPrototypeOf called on non-object")
                target.prototypeOf() ?: Null
            })
            setHidden("setPrototypeOf", fn(global, "setPrototypeOf") { _, args ->
                val target = args.getOrNull(0) as? GenericObject ?: return@fn global.wrap(false)
                val proto = args.getOrNull(1)?.takeIf { it !== Null && it !== Undefined }
                target.setPrototypeOf(proto)
                global.wrap(true)
            })
            setHidden("defineProperty", fn(global, "defineProperty") { _, args ->
                val target = args.getOrNull(0) ?: return@fn global.wrap(false)
                val objDefineProp = global.Object.get("defineProperty", Scopable.OR_NULL) as? BaseFunction
                if (objDefineProp != null) {
                    objDefineProp.call(global.Object, target, args.getOrNull(1) ?: Undefined, args.getOrNull(2) ?: Undefined)
                    global.wrap(true)
                } else {
                    global.wrap(false)
                }
            })
            setHidden("getOwnPropertyDescriptor", fn(global, "getOwnPropertyDescriptor") { _, args ->
                val target = args.getOrNull(0)
                    ?: throw JSError.JavaException("TypeError", "Reflect.getOwnPropertyDescriptor called on non-object")
                val objGetDesc = global.Object.get("getOwnPropertyDescriptor", Scopable.OR_NULL) as? BaseFunction
                objGetDesc?.call(global.Object, target, args.getOrNull(1) ?: Undefined) ?: Undefined
            })
        }
        global.setHidden("Reflect", reflectObj)

        // Proxy
        fun createProxyInstance(target: BaseObject, handler: BaseObject, revokedFlag: () -> Boolean): BaseObject {
            fun checkNotRevoked() {
                if (revokedFlag()) throw JSError.JavaException("TypeError", "Cannot perform operation on a revoked Proxy")
            }
            fun proxyDelete(key: String, or: Or<Boolean>): Boolean {
                checkNotRevoked()
                val trap = handler.get("deleteProperty", Scopable.OR_NULL) as? BaseFunction
                return if (trap != null) {
                    trap.call(handler, target, global.wrap(key)).toBool()
                } else {
                    target.delete(key, or)
                }
            }
            if (target is BaseFunction) {
                return object : AbstractFunction(global) {
                    override val isProxyObject: Boolean get() = true
                    override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                        checkNotRevoked()
                        val trap = handler.get("apply", Scopable.OR_NULL) as? BaseFunction
                        if (trap != null) {
                            val argsArr = GenericArray(global, global.Array, params.map { it as BaseObject? }.toTypedArray())
                            return trap.call(handler, target, _this, argsArr)
                        }
                        return target.call(_this, *params)
                    }
                    override fun construct(vararg params: BaseObject): BaseObject {
                        checkNotRevoked()
                        val trap = handler.get("construct", Scopable.OR_NULL) as? BaseFunction
                        if (trap != null) {
                            val argsArr = GenericArray(global, global.Array, params.map { it as BaseObject? }.toTypedArray())
                            return trap.call(handler, target, argsArr, this)
                        }
                        return target.construct(*params)
                    }
                    override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                        checkNotRevoked()
                        val trap = handler.get("get", Scopable.OR_NULL) as? BaseFunction
                        return if (trap != null) trap.call(handler, target, global.wrap(key), _this) else target.get(key, _this, or)
                    }
                    override fun set(key: String, value: BaseObject, _this: BaseObject, or: Or<Unit>) {
                        checkNotRevoked()
                        val trap = handler.get("set", Scopable.OR_NULL) as? BaseFunction
                        if (trap != null) trap.call(handler, target, global.wrap(key), value, _this)
                        else target.set(key, value, _this, or)
                    }
                    override fun deleteProperty(key: String): Boolean {
                        checkNotRevoked()
                        val trap = handler.get("deleteProperty", Scopable.OR_NULL) as? BaseFunction
                        return if (trap != null) trap.call(handler, target, global.wrap(key)).toBool() else target.deleteProperty(key)
                    }
                    override fun delete(key: String, or: Or<Boolean>): Boolean = proxyDelete(key, or)
                    override fun `in`(name: String): Boolean {
                        checkNotRevoked()
                        val trap = handler.get("has", Scopable.OR_NULL) as? BaseFunction
                        return if (trap != null) trap.call(handler, target, global.wrap(name)).toBool() else target.`in`(name)
                    }
                    override fun hasOwnProperty(key: String): Boolean {
                        checkNotRevoked()
                        val trap = handler.get("has", Scopable.OR_NULL) as? BaseFunction
                        return if (trap != null) trap.call(handler, target, global.wrap(key)).toBool() else target.hasOwnProperty(key)
                    }
                    override fun keys(): Set<String> {
                        checkNotRevoked()
                        val trap = handler.get("ownKeys", Scopable.OR_NULL) as? BaseFunction
                        if (trap != null) {
                            val arr = trap.call(handler, target)
                            val len = arr.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toInt() ?: 0
                            val out = LinkedHashSet<String>(len)
                            for (i in 0 until len) out.add(arr.get(i).toString())
                            return out
                        }
                        return target.keys()
                    }
                    override fun prototypeOf(): BaseObject? {
                        checkNotRevoked()
                        val trap = handler.get("getPrototypeOf", Scopable.OR_NULL) as? BaseFunction
                        if (trap != null) return trap.call(handler, target).takeUnless { it === Null || it === Undefined }
                        return target.prototypeOf()
                    }
                    override fun setPrototypeOf(prototype: BaseObject?) {
                        checkNotRevoked()
                        val trap = handler.get("setPrototypeOf", Scopable.OR_NULL) as? BaseFunction
                        if (trap != null) trap.call(handler, target, prototype ?: Null)
                        else target.setPrototypeOf(prototype)
                    }
                    override fun getProperty(key: String): BaseObject.Property? {
                        checkNotRevoked()
                        return target.getProperty(key)
                    }
                    override fun ownPropertyNames(): Set<String> {
                        checkNotRevoked()
                        return target.ownPropertyNames()
                    }
                    override fun get(symbol: Symbol.Instance): BaseObject? {
                        checkNotRevoked()
                        return target.get(symbol)
                    }
                    override fun set(symbol: Symbol.Instance, value: BaseObject) {
                        checkNotRevoked()
                        target.set(symbol, value)
                    }
                    override fun name(): String = target.name()
                }
            }
            return object : GenericObject(target.prototypeOf(), global) {
                override val isProxyObject: Boolean get() = true
                override fun prototypeOf(): BaseObject? {
                    checkNotRevoked()
                    val trap = handler.get("getPrototypeOf", Scopable.OR_NULL) as? BaseFunction
                    if (trap != null) return trap.call(handler, target).takeUnless { it === Null || it === Undefined }
                    return target.prototypeOf()
                }
                override fun setPrototypeOf(prototype: BaseObject?) {
                    checkNotRevoked()
                    val trap = handler.get("setPrototypeOf", Scopable.OR_NULL) as? BaseFunction
                    if (trap != null) trap.call(handler, target, prototype ?: Null)
                    else target.setPrototypeOf(prototype)
                }
                override fun getProperty(key: String): BaseObject.Property? {
                    checkNotRevoked()
                    return target.getProperty(key)
                }
                override fun ownPropertyNames(): Set<String> {
                    checkNotRevoked()
                    return target.ownPropertyNames()
                }
                override fun get(symbol: Symbol.Instance): BaseObject? {
                    checkNotRevoked()
                    return target.get(symbol)
                }
                override fun set(symbol: Symbol.Instance, value: BaseObject) {
                    checkNotRevoked()
                    target.set(symbol, value)
                }
                override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                    checkNotRevoked()
                    val trap = handler.get("get", Scopable.OR_NULL) as? BaseFunction
                    return if (trap != null) trap.call(handler, target, global.wrap(key), _this) else target.get(key, _this, or)
                }
                override fun set(key: String, value: BaseObject, _this: BaseObject, or: Or<Unit>) {
                    checkNotRevoked()
                    val trap = handler.get("set", Scopable.OR_NULL) as? BaseFunction
                    if (trap != null) trap.call(handler, target, global.wrap(key), value, _this)
                    else target.set(key, value, _this, or)
                }
                override fun deleteProperty(key: String): Boolean {
                    checkNotRevoked()
                    val trap = handler.get("deleteProperty", Scopable.OR_NULL) as? BaseFunction
                    return if (trap != null) trap.call(handler, target, global.wrap(key)).toBool() else target.deleteProperty(key)
                }
                override fun delete(key: String, or: Or<Boolean>): Boolean = proxyDelete(key, or)
                override fun `in`(name: String): Boolean {
                    checkNotRevoked()
                    val trap = handler.get("has", Scopable.OR_NULL) as? BaseFunction
                    return if (trap != null) trap.call(handler, target, global.wrap(name)).toBool() else target.`in`(name)
                }
                override fun hasOwnProperty(key: String): Boolean {
                    checkNotRevoked()
                    val trap = handler.get("has", Scopable.OR_NULL) as? BaseFunction
                    return if (trap != null) trap.call(handler, target, global.wrap(key)).toBool() else target.hasOwnProperty(key)
                }
                override fun keys(): Set<String> {
                    checkNotRevoked()
                    val trap = handler.get("ownKeys", Scopable.OR_NULL) as? BaseFunction
                    if (trap != null) {
                        val arr = trap.call(handler, target)
                        val len = arr.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toInt() ?: 0
                        val out = LinkedHashSet<String>(len)
                        for (i in 0 until len) out.add(arr.get(i).toString())
                        return out
                    }
                    return target.keys()
                }
            }
        }
        val proxyCtor = object : AbstractFunction(global) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Constructor Proxy requires 'new'")
            override fun construct(vararg params: BaseObject): BaseObject {
                val target = params.getOrNull(0)
                    ?: throw JSError.JavaException("TypeError", "Cannot create proxy with a non-object as target")
                val handler = params.getOrNull(1)
                    ?: throw JSError.JavaException("TypeError", "Cannot create proxy with a non-object as handler")
                if (isPrimitiveJsValue(target) || isPrimitiveJsValue(handler)) {
                    throw JSError.JavaException("TypeError", "Cannot create proxy with a non-object as target or handler")
                }
                return createProxyInstance(target, handler) { false }
            }
            override fun name(): String = "Proxy"
        }
        proxyCtor.setHidden("revocable", fn(global, "revocable") { _, args ->
            val target = args.getOrNull(0)
                ?: throw JSError.JavaException("TypeError", "Cannot create proxy with a non-object as target")
            val handler = args.getOrNull(1)
                ?: throw JSError.JavaException("TypeError", "Cannot create proxy with a non-object as handler")
            if (isPrimitiveJsValue(target) || isPrimitiveJsValue(handler)) {
                throw JSError.JavaException("TypeError", "Cannot create proxy with a non-object as target or handler")
            }
            var revoked = false
            val proxy = createProxyInstance(target, handler) { revoked }
            GenericObject(global).apply {
                set("proxy", proxy)
                setHidden("revoke", fn(global, "revoke") { _, _ -> revoked = true; Undefined })
            }
        })
        global.setHidden("Proxy", proxyCtor)
    }

    private fun installStructuredCloneAndMicrotask(global: Global, scheduler: NjsEventScheduler) {
        global.setHidden("__njsToArray", fn(global, "__njsToArray") { _, params ->
            val iterable = params.getOrNull(0) ?: return@fn GenericArray(global)
            if (iterable === Undefined || iterable === Null) return@fn GenericArray(global)
            if (iterable is GenericArray) return@fn iterable
            if (iterable is AbstractArray<*>) {
                val len = iterable.length()
                val items = arrayOfNulls<BaseObject>(len)
                for (i in 0 until len) items[i] = iterable.get(i)
                return@fn GenericArray(global, global.Array, items)
            }
            if (iterable is JSString.Instance) {
                val str = iterable.string
                val items = arrayOfNulls<BaseObject>(str.length)
                for (i in str.indices) items[i] = global.wrap(str[i].toString())
                return@fn GenericArray(global, global.Array, items)
            }
            val iterated = consumeIterable(global, iterable)
            if (iterated != null) {
                return@fn GenericArray(global, global.Array, iterated.toTypedArray<BaseObject?>())
            }
            val valuesFn = iterable.get("values", Scopable.OR_NULL) as? BaseFunction
            if (valuesFn != null) {
                val vals = valuesFn.call(iterable)
                consumeIterable(global, vals)?.let {
                    return@fn GenericArray(global, global.Array, it.toTypedArray<BaseObject?>())
                }
                if (vals is GenericArray) return@fn vals
            }
            val lenObj = iterable.get("length", Scopable.OR_NULL)
            val len = if (lenObj is JSNumber.Instance) lenObj.value.toInt().coerceAtLeast(0) else 0
            val out = arrayOfNulls<BaseObject>(len)
            for (i in 0 until len) out[i] = iterable.get(i)
            GenericArray(global, global.Array, out)
        })
        global.setHidden("queueMicrotask", fn(global, "queueMicrotask") { _, params ->
            val cb = params.getOrNull(0) as? BaseFunction
            if (cb != null) scheduler.queueMicrotask { cb.call(Undefined) }
            Undefined
        })
        global.setHidden("structuredClone", fn(global, "structuredClone") { _, params ->
            deepCloneJsValue(global, params.getOrNull(0) ?: Undefined)
        })
    }

    private fun deepCloneJsValue(global: Global, value: BaseObject): BaseObject {
        return when (value) {
            Undefined, Null -> value
            is JSBoolean.Instance, is JSNumber.Instance, is JSString.Instance -> value
            is Date.Instance -> {
                val dateCtor = global.get("Date") as? Date ?: Date(global)
                Date.Instance(dateCtor, global.Symbol.iteratorSymbol, global.String!!, global.Number!!, value.timestamp)
            }
            is GenericArray -> {
                val len = value.length()
                val arr = arrayOfNulls<BaseObject>(len)
                for (i in 0 until len) arr[i] = deepCloneJsValue(global, value.get(i))
                GenericArray(global, global.Array, arr)
            }
            is Uint8Array.Instance -> {
                val len = value.length()
                val ctorName = when (value) {
                    is Uint8ClampedArray.Instance -> "Uint8ClampedArray"
                    is Int8Array.Instance -> "Int8Array"
                    else -> "Uint8Array"
                }
                val ctor = global.get(ctorName, Scopable.OR_NULL) as? BaseFunction
                if (ctor != null) {
                    val clone = ctor.construct(global.wrap(len.toDouble()))
                    for (i in 0 until len) clone.set(i, value.get(i))
                    clone
                } else {
                    val copied = ByteArray(len) { i -> value.get(i).toInt().toByte() }
                    createUint8ArrayFromBytes(global, copied)
                }
            }
            is GenericObject -> {
                val copy = GenericObject(global)
                for (k in value.keys()) {
                    copy.set(k, deepCloneJsValue(global, value.get(k)))
                }
                copy
            }
            else -> value
        }
    }

    private fun sameValueZero(a: BaseObject, b: BaseObject): Boolean {
        if (a is JSNumber.Instance && b is JSNumber.Instance && a.value.isNaN() && b.value.isNaN()) return true
        return strictEq(a, b)
    }

    private fun strictEq(a: BaseObject, b: BaseObject): Boolean {
        if (a === b) return true
        if (a is JSNumber.Instance && b is JSNumber.Instance) return a.value == b.value
        if (a is JSString.Instance && b is JSString.Instance) return a.string == b.string
        if (a is JSBoolean.Instance && b is JSBoolean.Instance) return a.value == b.value
        return false
    }

    private fun percentEncode(input: String, keepUriReserved: Boolean): String {
        val unreserved = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.!~*'()"
        val reserved = ";/?:@&=+$,#"
        val bytes = input.encodeToByteArray()
        val sb = StringBuilder(bytes.size)
        for (b in bytes) {
            val code = b.toInt() and 0xFF
            val ch = code.toChar()
            if (code < 128 && (ch in unreserved || (keepUriReserved && ch in reserved))) {
                sb.append(ch)
            } else {
                sb.append('%')
                val hex = code.toString(16).uppercase()
                if (hex.length == 1) sb.append('0')
                sb.append(hex)
            }
        }
        return sb.toString()
    }

    private fun percentDecode(input: String): String {
        val bytes = ArrayList<Byte>(input.length)
        var i = 0
        while (i < input.length) {
            if (input[i] == '%' && i + 2 < input.length) {
                val hex = input.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    bytes.add(hex.toByte())
                    i += 3
                    continue
                }
            }
            for (b in input[i].toString().encodeToByteArray()) bytes.add(b)
            i++
        }
        return bytes.toByteArray().decodeToString()
    }

    internal fun createJsIterator(global: Global, items: List<BaseObject>): GenericObject {
        val iter = GenericObject(global)
        var cursor = 0
        iter.setHidden("next", fn(global, "next") { _, _ ->
            val step = GenericObject(global)
            if (cursor < items.size) {
                step.set("value", items[cursor++])
                step.set("done", global.wrap(false))
            } else {
                step.set("value", Undefined)
                step.set("done", global.wrap(true))
            }
            step
        })
        iter.set(global.Symbol.iteratorSymbol, fn(global, "[Symbol.iterator]") { _this, _ -> _this })
        return iter
    }

    internal fun consumeIterable(global: Global, iterable: BaseObject): List<BaseObject>? {
        val directNext = iterable.get("next", Scopable.OR_NULL) as? BaseFunction
        val iterSym = global.Symbol.iteratorSymbol
        var iterMethod: BaseFunction? = null
        var cur: BaseObject? = iterable
        var hops = 0
        while (cur != null && hops < 64) {
            val found = cur.get(iterSym)
            if (found != null) {
                iterMethod = found as? BaseFunction
                break
            }
            val next = cur.prototypeOf()
            if (next === cur) break
            cur = next
            hops++
        }
        val iterator: BaseObject
        val nextFn: BaseFunction?
        if (iterMethod != null) {
            iterator = iterMethod.call(iterable)
            nextFn = iterator.get("next", Scopable.OR_NULL) as? BaseFunction
        } else if (directNext != null) {
            iterator = iterable
            nextFn = directNext
        } else {
            return null
        }
        if (nextFn == null) return null
        val out = ArrayList<BaseObject>()
        var guard = 0
        while (guard++ < 1_000_000) {
            val step = nextFn.call(iterator)
            if (step.get("done", Scopable.OR_NULL)?.toBool() == true) break
            out.add(step.get("value", Scopable.OR_NULL) ?: Undefined)
        }
        return out
    }

    private fun fn(global: Global, name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(global) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
