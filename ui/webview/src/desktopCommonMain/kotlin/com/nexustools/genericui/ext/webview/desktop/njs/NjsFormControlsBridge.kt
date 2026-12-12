package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomNode
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Date
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Or
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

/**
 * Full W3C HTML5 Form Controls, Constraint Validation, `ValidityState`, `File`/`FileList`,
 * `RadioNodeList`, `<form>`, `<fieldset>`, `<datalist>`, `<output>`, `<progress>`, `<meter>`,
 * `<details>`, `<dialog>`, `<label>`, `<optgroup>`, and `<option>` bindings for NJS.
 */
class NjsFormControlsBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine,
    private val registry: NjsDomNodeRegistry,
    private val events: NjsDomEventSystem,
    private val scheduler: NjsEventScheduler,
    private val onHostPluginRequest: (String, String, BinaryValue?) -> BinaryValue? = { _, _, _ -> null }
) {
    companion object {
        private val LISTED_FORM_TAGS: Set<String> = setOf(
            "input", "select", "textarea", "button", "fieldset", "output", "object"
        )
        private val LABELABLE_TAGS: Set<String> = setOf(
            "input", "select", "textarea", "button", "output", "progress", "meter"
        )
        private val VALID_ENCTYPES: Set<String> = setOf(
            "application/x-www-form-urlencoded",
            "multipart/form-data",
            "text/plain"
        )
        private val VALID_METHODS: Set<String> = setOf("get", "post", "dialog")
    }

    private lateinit var validityStateCtor: AbstractFunction
    private lateinit var radioNodeListCtor: AbstractFunction
    private val dialogReturnValues = LinkedHashMap<WebDomElement, String>()
    private val outputDefaultValues = LinkedHashMap<WebDomElement, String>()
    private val outputDirtyValues = HashSet<WebDomElement>()

    fun install() {
        val windowObj = jsGlobal.get("window", Scopable.OR_NULL) as? GenericObject
        val htmlElemProto = (jsGlobal.get("HTMLElement", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        val nodeListProto = (jsGlobal.get("NodeList", Scopable.OR_NULL) as? BaseFunction)?.prototype()

        val tagCtors = listOf(
            "HTMLInputElement" to "input",
            "HTMLTextAreaElement" to "textarea",
            "HTMLSelectElement" to "select",
            "HTMLButtonElement" to "button",
            "HTMLFormElement" to "form",
            "HTMLFieldSetElement" to "fieldset",
            "HTMLDataListElement" to "datalist",
            "HTMLOutputElement" to "output",
            "HTMLProgressElement" to "progress",
            "HTMLMeterElement" to "meter",
            "HTMLDetailsElement" to "details",
            "HTMLDialogElement" to "dialog",
            "HTMLLabelElement" to "label",
            "HTMLOptGroupElement" to "optgroup",
            "HTMLOptionElement" to "option"
        )
        for ((ctorName, tag) in tagCtors) {
            val ctor = ensureElementConstructor(ctorName, htmlElemProto)
            jsGlobal.setHidden(ctorName, ctor)
            windowObj?.setHidden(ctorName, ctor)
            registry.registerHtmlTagConstructor(tag, ctor)
        }

        validityStateCtor = illegalConstructor("ValidityState", null)
        radioNodeListCtor = illegalConstructor("RadioNodeList", nodeListProto)
        jsGlobal.setHidden("ValidityState", validityStateCtor)
        jsGlobal.setHidden("RadioNodeList", radioNodeListCtor)
        windowObj?.setHidden("ValidityState", validityStateCtor)
        windowObj?.setHidden("RadioNodeList", radioNodeListCtor)

        WebFileListBuilder.installConstructors(jsGlobal)

        registry.registerElementBindHook("input") { el, js -> attachInputApis(el, js) }
        registry.registerElementBindHook("textarea") { el, js -> attachTextAreaApis(el, js) }
        registry.registerElementBindHook("select") { el, js -> attachSelectApis(el, js) }
        registry.registerElementBindHook("button") { el, js -> attachButtonApis(el, js) }
        registry.registerElementBindHook("form") { el, js -> attachFormApis(el, js) }
        registry.registerElementBindHook("fieldset") { el, js -> attachFieldSetApis(el, js) }
        registry.registerElementBindHook("datalist") { el, js -> attachDataListApis(el, js) }
        registry.registerElementBindHook("output") { el, js -> attachOutputApis(el, js) }
        registry.registerElementBindHook("progress") { el, js -> attachProgressApis(el, js) }
        registry.registerElementBindHook("meter") { el, js -> attachMeterApis(el, js) }
        registry.registerElementBindHook("details") { el, js -> attachDetailsApis(el, js) }
        registry.registerElementBindHook("dialog") { el, js -> attachDialogApis(el, js) }
        registry.registerElementBindHook("label") { el, js -> attachLabelApis(el, js) }
        registry.registerElementBindHook("optgroup") { el, js -> attachOptGroupApis(el, js) }
        registry.registerElementBindHook("option") { el, js -> attachOptionApis(el, js) }
    }

    fun clearTransientState() {
        dialogReturnValues.clear()
        outputDefaultValues.clear()
        outputDirtyValues.clear()
        WebFormInputValidator.clearAll()
    }

    private fun attachInputApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("type", fn("get_type") { _, _ ->
            jsGlobal.wrap(WebFormInputValidator.resolveInputType(el))
        }, fn("set_type") { _, p ->
            el.setAttribute("type", p.getOrNull(0)?.toString().orEmpty())
            engine.markDomTreeDirty()
            Undefined
        })
        defineStringAttrProp(el, js, "name")
        defineStringAttrProp(el, js, "accept")
        defineStringAttrProp(el, js, "alt")
        defineStringAttrProp(el, js, "autocomplete")
        defineStringAttrProp(el, js, "capture")
        defineStringAttrProp(el, js, "dirName", "dirname")
        defineStringAttrProp(el, js, "max")
        defineStringAttrProp(el, js, "min")
        defineStringAttrProp(el, js, "pattern")
        defineStringAttrProp(el, js, "placeholder")
        defineStringAttrProp(el, js, "step")
        defineResolvedUrlAttrProp(el, js, "src")

        defineBoolAttrProp(el, js, "autofocus")
        defineBoolAttrProp(el, js, "multiple")
        defineBoolAttrProp(el, js, "readOnly", "readonly")
        defineBoolAttrProp(el, js, "required")
        defineBoolAttrProp(el, js, "webkitdirectory")

        js.defineProperty("disabled", fn("get_disabled") { _, _ ->
            jsGlobal.wrap(el.isEffectivelyDisabled())
        }, fn("set_disabled") { _, p ->
            if (p.getOrNull(0)?.toBool() == true) el.setAttribute("disabled", "") else el.removeAttribute("disabled")
            engine.markDomTreeDirty()
            Undefined
        })

        js.defineProperty("size", fn("get_size") { _, _ ->
            val raw = el.getAttribute("size")?.toIntOrNull()
            jsGlobal.wrap((if (raw != null && raw > 0) raw else 20).toDouble())
        }, fn("set_size") { _, p ->
            val v = p.getOrNull(0)?.toInt() ?: 20
            if (v <= 0) {
                throw JSError.JavaException("IndexSizeError", "Failed to set 'size' property on 'HTMLInputElement': value ($v) must be positive.")
            }
            el.setAttribute("size", v.toString())
            Undefined
        })

        defineIntLengthAttrProp(el, js, "minLength", "minlength")
        defineIntLengthAttrProp(el, js, "maxLength", "maxlength")

        js.defineProperty("width", fn("get_width") { _, _ ->
            jsGlobal.wrap((el.getAttribute("width")?.toIntOrNull()?.coerceAtLeast(0) ?: 0).toDouble())
        }, fn("set_width") { _, p ->
            val v = (p.getOrNull(0)?.toInt() ?: 0).coerceAtLeast(0)
            el.setAttribute("width", v.toString())
            engine.markDomTreeDirty()
            Undefined
        })
        js.defineProperty("height", fn("get_height") { _, _ ->
            jsGlobal.wrap((el.getAttribute("height")?.toIntOrNull()?.coerceAtLeast(0) ?: 0).toDouble())
        }, fn("set_height") { _, p ->
            val v = (p.getOrNull(0)?.toInt() ?: 0).coerceAtLeast(0)
            el.setAttribute("height", v.toString())
            engine.markDomTreeDirty()
            Undefined
        })

        js.defineProperty("value", fn("get_value") { _, _ ->
            jsGlobal.wrap(WebFormInputValidator.getValue(el))
        }, fn("set_value") { _, p ->
            val raw = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            WebFormInputValidator.setValue(el, raw)
            engine.markDomTreeDirty()
            Undefined
        })
        js.defineProperty("defaultValue", fn("get_defaultValue") { _, _ ->
            jsGlobal.wrap(el.getAttribute("value").orEmpty())
        }, fn("set_defaultValue") { _, p ->
            val raw = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            el.setAttribute("value", raw)
            engine.markDomTreeDirty()
            Undefined
        })

        js.defineProperty("checked", fn("get_checked") { _, _ ->
            jsGlobal.wrap(el.checked)
        }, fn("set_checked") { _, p ->
            el.checked = p.getOrNull(0)?.toBool() ?: false
            engine.markDomTreeDirty()
            Undefined
        })
        js.defineProperty("defaultChecked", fn("get_defaultChecked") { _, _ ->
            jsGlobal.wrap(el.defaultChecked)
        }, fn("set_defaultChecked") { _, p ->
            el.defaultChecked = p.getOrNull(0)?.toBool() ?: false
            engine.markDomTreeDirty()
            Undefined
        })
        js.defineProperty("indeterminate", fn("get_indeterminate") { _, _ ->
            jsGlobal.wrap(el.isIndeterminateState)
        }, fn("set_indeterminate") { _, p ->
            el.isIndeterminateState = p.getOrNull(0)?.toBool() ?: false
            engine.markDomTreeDirty()
            Undefined
        })

        js.defineProperty("valueAsNumber", fn("get_valueAsNumber") { _, _ ->
            val num = WebFormInputValidator.valueAsNumber(el)
            if (num.isNaN()) jsGlobal.NaN else jsGlobal.wrap(num)
        }, fn("set_valueAsNumber") { _, p ->
            val arg = p.getOrNull(0)
            val v = if (arg == null || arg === Undefined || arg === Null) Double.NaN else arg.toDouble()
            WebFormInputValidator.setValueAsNumber(el, v)
            engine.markDomTreeDirty()
            Undefined
        })

        js.defineProperty("valueAsDate", fn("get_valueAsDate") { _, _ ->
            val ms = WebFormInputValidator.valueAsDateEpochMs(el) ?: return@fn Null
            val dateCtor = jsGlobal.get("Date", Scopable.OR_NULL) as? Date
            if (dateCtor != null) {
                Date.Instance(dateCtor, jsGlobal.Symbol.iteratorSymbol, jsGlobal.String!!, jsGlobal.Number!!, ms.toDouble())
            } else {
                Null
            }
        }, fn("set_valueAsDate") { _, p ->
            val arg = p.getOrNull(0)
            val ms: Long? = when {
                arg == null || arg === Null || arg === Undefined -> null
                arg is Date.Instance -> if (arg.timestamp.isNaN()) null else arg.timestamp.toLong()
                else -> {
                    val d = arg.toDouble()
                    if (d.isNaN()) null else d.toLong()
                }
            }
            WebFormInputValidator.setValueAsDateEpochMs(el, ms)
            engine.markDomTreeDirty()
            Undefined
        })

        js.setHidden("stepUp", fn("stepUp") { _, p ->
            val n = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 1
            WebFormInputValidator.stepUp(el, n)
            engine.markDomTreeDirty()
            Undefined
        })
        js.setHidden("stepDown", fn("stepDown") { _, p ->
            val n = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 1
            WebFormInputValidator.stepDown(el, n)
            engine.markDomTreeDirty()
            Undefined
        })

        js.defineProperty("list", fn("get_list") { _, _ ->
            val listId = el.getAttribute("list")?.takeIf { it.isNotEmpty() } ?: return@fn Null
            val target = (el.ownerDocument ?: engine.document).getElementById(listId)
                ?.takeIf { it.lowerTagName == "datalist" }
            registry.wrapNodeOrNull(target)
        }, jsGlobal.NOOP)

        js.defineProperty("files", fn("get_files") { _, _ ->
            if (WebFormInputValidator.resolveInputType(el) != "file") {
                return@fn Null
            }
            val existing = WebFormInputValidator.getFilesObject(el)
            if (existing != null) return@fn existing
            val emptyList = WebFileListBuilder.createEmptyFileList(jsGlobal)
            WebFormInputValidator.setFilesState(el, emptyList, 0, "")
            emptyList
        }, fn("set_files") { _, p ->
            if (WebFormInputValidator.resolveInputType(el) != "file") {
                return@fn Undefined
            }
            val arg = p.getOrNull(0)
            if (arg == null || arg === Null) {
                val emptyList = WebFileListBuilder.createEmptyFileList(jsGlobal)
                WebFormInputValidator.setFilesState(el, emptyList, 0, "")
                engine.markDomTreeDirty()
                return@fn Undefined
            }
            if (!WebFileListBuilder.isFileList(arg)) {
                throw JSError.JavaException(
                    "TypeError",
                    "Failed to set the 'files' property on 'HTMLInputElement': Failed to convert value to 'FileList'."
                )
            }
            val files = WebFileListBuilder.unwrapFileList(arg)
            val firstName = files.firstOrNull()?.get("name", Scopable.OR_NULL)?.toString().orEmpty()
            WebFormInputValidator.setFilesState(el, arg, files.size, firstName)
            engine.markDomTreeDirty()
            Undefined
        })

        js.setHidden("showPicker", fn("showPicker") { _, _ ->
            if (el.isEffectivelyDisabled() || el.hasAttribute("readonly")) {
                throw JSError.JavaException("InvalidStateError", "Cannot show picker on disabled or readonly input.")
            }
            if (WebFormInputValidator.resolveInputType(el) == "file") {
                openFileChooserForInput(el)
            }
            Undefined
        })

        // Hook non-prevented click on <input type="file"> to trigger host file chooser
        val clickHookInstalled = el.getPluginAttachment("webview.fileClickHook") == true
        if (!clickHookInstalled) {
            el.setPluginAttachment("webview.fileClickHook", true)
            val cb = fn("onFileInputClick") { _, args ->
                val evt = args.getOrNull(0)
                val prevented = evt?.get("defaultPrevented", Scopable.OR_NULL)?.toBool() == true
                if (!prevented &&
                    WebFormInputValidator.resolveInputType(el) == "file" &&
                    !el.isEffectivelyDisabled()
                ) {
                    openFileChooserForInput(el)
                }
                Undefined
            }
            val addFn = js.get("addEventListener", Scopable.OR_NULL) as? BaseFunction
            addFn?.call(js, jsGlobal.wrap("click"), cb)
        }

        attachSelectionApis(el, js)
        attachFormOverrideAttrs(el, js)
        attachFormAndLabels(el, js)
        attachConstraintValidation(el, js)
    }

    private fun openFileChooserForInput(el: WebDomElement) {
        val accept = el.getAttribute("accept").orEmpty()
        val multiple = el.hasAttribute("multiple")
        val reqPayload = BinaryValue.ofObject(
            mapOf(
                "accept" to BinaryValue.ofString(accept),
                "multiple" to BinaryValue.ofBoolean(multiple)
            )
        )
        val response = onHostPluginRequest(WebFileListBuilder.PLUGIN_ID, WebFileListBuilder.CMD_OPEN, reqPayload)
        if (response != null && !response.isNull) {
            val items = when {
                response.isArray -> response.arrayElements
                response.isObject || response.isMap -> response["files"]?.arrayElements.orEmpty()
                else -> emptyList()
            }
            if (items.isNotEmpty()) {
                val fileList = WebFileListBuilder.createFileListFromPayload(jsGlobal, response)
                val unwrapped = WebFileListBuilder.unwrapFileList(fileList)
                val firstName = unwrapped.firstOrNull()?.get("name", Scopable.OR_NULL)?.toString().orEmpty()
                WebFormInputValidator.setFilesState(el, fileList, unwrapped.size, firstName)
                engine.markDomTreeDirty()
                events.dispatchSimpleEvent(el, "input", bubbles = true, composed = true)
                events.dispatchSimpleEvent(el, "change", bubbles = true)
            }
        }
    }

    private fun attachTextAreaApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("type", fn("get_type") { _, _ -> jsGlobal.wrap("textarea") }, jsGlobal.NOOP)
        defineStringAttrProp(el, js, "name")
        defineStringAttrProp(el, js, "placeholder")
        defineStringAttrProp(el, js, "autocomplete")
        defineStringAttrProp(el, js, "dirName", "dirname")
        defineBoolAttrProp(el, js, "autofocus")
        defineBoolAttrProp(el, js, "readOnly", "readonly")
        defineBoolAttrProp(el, js, "required")

        js.defineProperty("disabled", fn("get_disabled") { _, _ ->
            jsGlobal.wrap(el.isEffectivelyDisabled())
        }, fn("set_disabled") { _, p ->
            if (p.getOrNull(0)?.toBool() == true) el.setAttribute("disabled", "") else el.removeAttribute("disabled")
            engine.markDomTreeDirty()
            Undefined
        })

        js.defineProperty("wrap", fn("get_wrap") { _, _ ->
            jsGlobal.wrap(el.getAttribute("wrap") ?: "soft")
        }, fn("set_wrap") { _, p ->
            val v = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            el.setAttribute("wrap", v)
            Undefined
        })

        js.defineProperty("rows", fn("get_rows") { _, _ ->
            val r = el.getAttribute("rows")?.toIntOrNull()?.takeIf { it > 0 } ?: 2
            jsGlobal.wrap(r.toDouble())
        }, fn("set_rows") { _, p ->
            val r = (p.getOrNull(0)?.toInt() ?: 2).coerceAtLeast(1)
            el.setAttribute("rows", r.toString())
            engine.markDomTreeDirty()
            Undefined
        })
        js.defineProperty("cols", fn("get_cols") { _, _ ->
            val c = el.getAttribute("cols")?.toIntOrNull()?.takeIf { it > 0 } ?: 20
            jsGlobal.wrap(c.toDouble())
        }, fn("set_cols") { _, p ->
            val c = (p.getOrNull(0)?.toInt() ?: 20).coerceAtLeast(1)
            el.setAttribute("cols", c.toString())
            engine.markDomTreeDirty()
            Undefined
        })

        defineIntLengthAttrProp(el, js, "minLength", "minlength")
        defineIntLengthAttrProp(el, js, "maxLength", "maxlength")

        js.defineProperty("value", fn("get_value") { _, _ ->
            jsGlobal.wrap(WebFormInputValidator.getValue(el))
        }, fn("set_value") { _, p ->
            val raw = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            WebFormInputValidator.setValue(el, raw)
            engine.markDomTreeDirty()
            Undefined
        })
        js.defineProperty("defaultValue", fn("get_defaultValue") { _, _ ->
            jsGlobal.wrap(el.textContent)
        }, fn("set_defaultValue") { _, p ->
            el.textContent = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            engine.markDomTreeDirty()
            Undefined
        })
        js.defineProperty("textLength", fn("get_textLength") { _, _ ->
            jsGlobal.wrap(WebFormInputValidator.getValue(el).length.toDouble())
        }, jsGlobal.NOOP)

        attachSelectionApis(el, js)
        attachFormAndLabels(el, js)
        attachConstraintValidation(el, js)
    }

    private fun attachSelectApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("type", fn("get_type") { _, _ ->
            jsGlobal.wrap(if (el.hasAttribute("multiple")) "select-multiple" else "select-one")
        }, jsGlobal.NOOP)
        defineStringAttrProp(el, js, "name")
        defineStringAttrProp(el, js, "autocomplete")
        defineBoolAttrProp(el, js, "autofocus")
        defineBoolAttrProp(el, js, "required")
        js.defineProperty("multiple", fn("get_multiple") { _, _ ->
            jsGlobal.wrap(el.hasAttribute("multiple"))
        }, fn("set_multiple") { _, p ->
            if (p.getOrNull(0)?.toBool() == true) el.setAttribute("multiple", "") else el.removeAttribute("multiple")
            engine.markDomTreeDirty()
            Undefined
        })
        js.defineProperty("disabled", fn("get_disabled") { _, _ ->
            jsGlobal.wrap(el.isEffectivelyDisabled())
        }, fn("set_disabled") { _, p ->
            if (p.getOrNull(0)?.toBool() == true) el.setAttribute("disabled", "") else el.removeAttribute("disabled")
            engine.markDomTreeDirty()
            Undefined
        })
        js.defineProperty("size", fn("get_size") { _, _ ->
            jsGlobal.wrap((el.getAttribute("size")?.toIntOrNull()?.coerceAtLeast(0) ?: 0).toDouble())
        }, fn("set_size") { _, p ->
            el.setAttribute("size", (p.getOrNull(0)?.toInt() ?: 0).coerceAtLeast(0).toString())
            engine.markDomTreeDirty()
            Undefined
        })

        fun addOptionHelper(optArg: BaseObject?, beforeArg: BaseObject?) {
            val optEl = registry.unwrapElement(optArg) ?: return
            if (beforeArg == null || beforeArg === Null || beforeArg === Undefined) {
                el.appendChild(optEl)
            } else {
                val beforeEl = if (beforeArg is com.nexustools.njs.runtime.JSNumber.Instance) {
                    el.collectOptions().getOrNull(beforeArg.toInt())
                } else {
                    registry.unwrapElement(beforeArg)
                }
                if (beforeEl != null && beforeEl.parentNode != null) {
                    beforeEl.parentNode!!.insertBefore(optEl, beforeEl)
                } else {
                    el.appendChild(optEl)
                }
            }
            engine.markDomTreeDirty()
        }

        fun removeOptionAt(idx: Int) {
            val opts = el.collectOptions()
            if (idx in opts.indices) {
                opts[idx].remove()
                engine.markDomTreeDirty()
            }
        }

        val optionsCollection = object : GenericObject(jsGlobal) {
            init {
                setHidden("item", fn("item") { _, p ->
                    val idx = p.getOrNull(0)?.toInt() ?: -1
                    val opts = el.collectOptions()
                    if (idx in opts.indices) registry.wrapNode(opts[idx]) else Null
                })
                setHidden("namedItem", fn("namedItem") { _, p ->
                    val name = p.getOrNull(0)?.toString().orEmpty()
                    val match = el.collectOptions().firstOrNull {
                        it.id == name || it.getAttribute("name") == name
                    }
                    registry.wrapNodeOrNull(match)
                })
                setHidden("add", fn("add") { _, p ->
                    addOptionHelper(p.getOrNull(0), p.getOrNull(1))
                    Undefined
                })
                setHidden("remove", fn("remove") { _, p ->
                    p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt()?.let { removeOptionAt(it) }
                    Undefined
                })
                set(jsGlobal.Symbol.iteratorSymbol, fn("[Symbol.iterator]") { _, _ ->
                    val items = el.collectOptions().map { registry.wrapNode(it) as BaseObject }
                    NjsEs6Polyfills.createJsIterator(jsGlobal, items)
                })
            }

            override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                val opts = el.collectOptions()
                if (key == "length") return jsGlobal.wrap(opts.size.toDouble())
                if (key == "selectedIndex") {
                    val idx = opts.indexOfFirst { it.checked }
                        .let { if (it < 0 && !el.hasAttribute("multiple") && opts.isNotEmpty()) 0 else it }
                    return jsGlobal.wrap(idx.toDouble())
                }
                val idx = key.toIntOrNull()
                if (idx != null) return if (idx in opts.indices) registry.wrapNode(opts[idx]) else Undefined
                return super.get(key, _this, or)
            }

            override fun get(index: Int, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                val opts = el.collectOptions()
                return if (index in opts.indices) registry.wrapNode(opts[index]) else Undefined
            }
        }

        js.defineProperty("options", fn("get_options") { _, _ -> optionsCollection }, jsGlobal.NOOP)
        js.defineProperty("length", fn("get_length") { _, _ ->
            jsGlobal.wrap(el.collectOptions().size.toDouble())
        }, fn("set_length") { _, p ->
            val targetLen = (p.getOrNull(0)?.toInt() ?: 0).coerceAtLeast(0)
            val opts = el.collectOptions()
            if (targetLen < opts.size) {
                for (i in opts.lastIndex downTo targetLen) {
                    opts[i].remove()
                }
                engine.markDomTreeDirty()
            } else if (targetLen > opts.size) {
                val doc = el.ownerDocument ?: engine.document
                repeat(targetLen - opts.size) {
                    el.appendChild(doc.createElement("option"))
                }
                engine.markDomTreeDirty()
            }
            Undefined
        })
        js.setHidden("item", fn("item") { _, p ->
            val idx = p.getOrNull(0)?.toInt() ?: -1
            val opts = el.collectOptions()
            if (idx in opts.indices) registry.wrapNode(opts[idx]) else Null
        })
        js.setHidden("namedItem", fn("namedItem") { _, p ->
            val name = p.getOrNull(0)?.toString().orEmpty()
            val match = el.collectOptions().firstOrNull {
                it.id == name || it.getAttribute("name") == name
            }
            registry.wrapNodeOrNull(match)
        })
        js.setHidden("add", fn("add") { _, p ->
            addOptionHelper(p.getOrNull(0), p.getOrNull(1))
            Undefined
        })
        js.setHidden("remove", fn("remove") { _, p ->
            if (p.isEmpty() || p[0] === Undefined) {
                el.remove()
            } else {
                removeOptionAt(p[0].toInt())
            }
            Undefined
        })

        js.defineProperty("selectedOptions", fn("get_selectedOptions") { _, _ ->
            val opts = el.collectOptions()
            val sel = opts.filter { it.checked }.ifEmpty {
                if (!el.hasAttribute("multiple") && opts.isNotEmpty()) listOf(opts.first()) else emptyList()
            }
            registry.wrapElementList(sel)
        }, jsGlobal.NOOP)
        js.defineProperty("selectedIndex", fn("get_selectedIndex") { _, _ ->
            val opts = el.collectOptions()
            val idx = opts.indexOfFirst { it.checked }
                .let { if (it < 0 && !el.hasAttribute("multiple") && opts.isNotEmpty()) 0 else it }
            jsGlobal.wrap(idx.toDouble())
        }, fn("set_selectedIndex") { _, p ->
            val targetIdx = p.getOrNull(0)?.toInt() ?: -1
            val opts = el.collectOptions()
            opts.forEachIndexed { idx, opt -> opt.checked = (idx == targetIdx) }
            engine.markDomTreeDirty()
            Undefined
        })
        js.defineProperty("value", fn("get_value") { _, _ ->
            jsGlobal.wrap(el.value)
        }, fn("set_value") { _, p ->
            el.value = p.getOrNull(0)?.toString().orEmpty()
            engine.markDomTreeDirty()
            Undefined
        })

        attachFormAndLabels(el, js)
        attachConstraintValidation(el, js)
    }

    private fun attachOptionApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("disabled", fn("get_disabled") { _, _ ->
            val parentDisabled = el.parentElement?.let { p -> p.lowerTagName == "optgroup" && p.hasAttribute("disabled") } == true
            jsGlobal.wrap(el.hasAttribute("disabled") || parentDisabled)
        }, fn("set_disabled") { _, p ->
            if (p.getOrNull(0)?.toBool() == true) el.setAttribute("disabled", "") else el.removeAttribute("disabled")
            engine.markDomTreeDirty()
            Undefined
        })
        js.defineProperty("form", fn("get_form") { _, _ ->
            var cur = el.parentElement
            while (cur != null && cur.lowerTagName != "select") cur = cur.parentElement
            registry.wrapNodeOrNull(cur?.findOwningForm())
        }, jsGlobal.NOOP)
        js.defineProperty("label", fn("get_label") { _, _ ->
            jsGlobal.wrap(el.getAttribute("label") ?: el.textContent)
        }, fn("set_label") { _, p ->
            el.setAttribute("label", p.getOrNull(0)?.toString().orEmpty())
            Undefined
        })
        js.defineProperty("defaultSelected", fn("get_defaultSelected") { _, _ ->
            jsGlobal.wrap(el.defaultChecked)
        }, fn("set_defaultSelected") { _, p ->
            el.defaultChecked = p.getOrNull(0)?.toBool() ?: false
            Undefined
        })
        js.defineProperty("selected", fn("get_selected") { _, _ ->
            jsGlobal.wrap(el.checked)
        }, fn("set_selected") { _, p ->
            el.checked = p.getOrNull(0)?.toBool() ?: false
            engine.markDomTreeDirty()
            Undefined
        })
        js.defineProperty("value", fn("get_value") { _, _ ->
            jsGlobal.wrap(el.value)
        }, fn("set_value") { _, p ->
            el.value = p.getOrNull(0)?.toString().orEmpty()
            engine.markDomTreeDirty()
            Undefined
        })
        js.defineProperty("text", fn("get_text") { _, _ ->
            jsGlobal.wrap(el.textContent)
        }, fn("set_text") { _, p ->
            el.textContent = p.getOrNull(0)?.toString().orEmpty()
            engine.markDomTreeDirty()
            Undefined
        })
        js.defineProperty("index", fn("get_index") { _, _ ->
            var cur = el.parentElement
            while (cur != null && cur.lowerTagName != "select") cur = cur.parentElement
            val idx = cur?.collectOptions()?.indexOf(el)?.takeIf { it >= 0 } ?: 0
            jsGlobal.wrap(idx.toDouble())
        }, jsGlobal.NOOP)
    }

    private fun attachOptGroupApis(el: WebDomElement, js: GenericObject) {
        defineBoolAttrProp(el, js, "disabled")
        defineStringAttrProp(el, js, "label")
    }

    private fun attachButtonApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("type", fn("get_type") { _, _ ->
            jsGlobal.wrap(WebFormInputValidator.resolveInputType(el))
        }, fn("set_type") { _, p ->
            el.setAttribute("type", p.getOrNull(0)?.toString().orEmpty())
            engine.markDomTreeDirty()
            Undefined
        })
        defineStringAttrProp(el, js, "name")
        defineStringAttrProp(el, js, "value")
        defineBoolAttrProp(el, js, "autofocus")
        js.defineProperty("disabled", fn("get_disabled") { _, _ ->
            jsGlobal.wrap(el.isEffectivelyDisabled())
        }, fn("set_disabled") { _, p ->
            if (p.getOrNull(0)?.toBool() == true) el.setAttribute("disabled", "") else el.removeAttribute("disabled")
            engine.markDomTreeDirty()
            Undefined
        })
        attachFormOverrideAttrs(el, js)
        attachFormAndLabels(el, js)
        attachConstraintValidation(el, js)
    }

    private fun attachFormApis(formEl: WebDomElement, js: GenericObject) {
        defineStringAttrProp(formEl, js, "name")
        defineStringAttrProp(formEl, js, "target")
        defineStringAttrProp(formEl, js, "acceptCharset", "accept-charset")
        defineStringAttrProp(formEl, js, "autocomplete")
        defineBoolAttrProp(formEl, js, "noValidate", "novalidate")

        js.defineProperty("action", fn("get_action") { _, _ ->
            val raw = formEl.getAttribute("action")
            val docUrl = formEl.ownerDocument?.url ?: engine.document.url
            if (raw.isNullOrEmpty()) jsGlobal.wrap(docUrl)
            else jsGlobal.wrap(engine.resourceLoader.resolveUrl(raw, engine.resolveDocumentBaseUrl(docUrl)))
        }, fn("set_action") { _, p ->
            val v = p.getOrNull(0)
            if (v == null || v === Null || v === Undefined) formEl.removeAttribute("action")
            else formEl.setAttribute("action", v.toString())
            Undefined
        })

        js.defineProperty("method", fn("get_method") { _, _ ->
            val raw = formEl.getAttribute("method")?.trim()?.lowercase()
            jsGlobal.wrap(if (raw in VALID_METHODS) raw!! else "get")
        }, fn("set_method") { _, p ->
            formEl.setAttribute("method", p.getOrNull(0)?.toString().orEmpty())
            Undefined
        })

        val enctypeGetter = fn("get_enctype") { _, _ ->
            val raw = formEl.getAttribute("enctype")?.trim()?.lowercase()
            jsGlobal.wrap(if (raw in VALID_ENCTYPES) raw!! else "application/x-www-form-urlencoded")
        }
        val enctypeSetter = fn("set_enctype") { _, p ->
            formEl.setAttribute("enctype", p.getOrNull(0)?.toString().orEmpty())
            Undefined
        }
        js.defineProperty("enctype", enctypeGetter, enctypeSetter)
        js.defineProperty("encoding", enctypeGetter, enctypeSetter)

        val elementsCollection = object : GenericObject(jsGlobal) {
            init {
                setHidden("item", fn("item") { _, p ->
                    val idx = p.getOrNull(0)?.toInt() ?: -1
                    val list = collectFormElements(formEl)
                    if (idx in list.indices) registry.wrapNode(list[idx]) else Null
                })
                setHidden("namedItem", fn("namedItem") { _, p ->
                    val name = p.getOrNull(0)?.toString().orEmpty()
                    resolveNamedFormItem(formEl, name)
                })
                set(jsGlobal.Symbol.iteratorSymbol, fn("[Symbol.iterator]") { _, _ ->
                    val items = collectFormElements(formEl).map { registry.wrapNode(it) as BaseObject }
                    NjsEs6Polyfills.createJsIterator(jsGlobal, items)
                })
            }

            override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                val list = collectFormElements(formEl)
                if (key == "length") return jsGlobal.wrap(list.size.toDouble())
                val idx = key.toIntOrNull()
                if (idx != null) return if (idx in list.indices) registry.wrapNode(list[idx]) else Undefined
                super.get(key, _this, Scopable.OR_NULL)?.let { return it }
                if (key.isNotEmpty()) {
                    val named = list.filter { it.id == key || it.getAttribute("name") == key }
                    if (named.isNotEmpty()) {
                        return if (named.size == 1) registry.wrapNode(named[0]) else buildRadioNodeList(named)
                    }
                }
                return super.get(key, _this, or)
            }

            override fun get(index: Int, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                val list = collectFormElements(formEl)
                return if (index in list.indices) registry.wrapNode(list[index]) else Undefined
            }
        }

        js.defineProperty("elements", fn("get_elements") { _, _ -> elementsCollection }, jsGlobal.NOOP)
        js.defineProperty("length", fn("get_length") { _, _ ->
            jsGlobal.wrap(collectFormElements(formEl).size.toDouble())
        }, jsGlobal.NOOP)

        fun validateFormControls(): Boolean {
            var allOk = true
            for (c in collectFormElements(formEl)) {
                if (WebFormInputValidator.willValidate(c) && !WebFormInputValidator.evaluateValidity(c).valid) {
                    events.dispatchSimpleEvent(c, "invalid", bubbles = false, cancelable = true)
                    allOk = false
                }
            }
            return allOk
        }

        js.setHidden("checkValidity", fn("checkValidity") { _, _ ->
            jsGlobal.wrap(validateFormControls())
        })
        js.setHidden("reportValidity", fn("reportValidity") { _, _ ->
            jsGlobal.wrap(validateFormControls())
        })

        js.setHidden("submit", fn("submit") { _, _ ->
            // Programmatic HTMLFormElement.submit() submits directly without firing submit event or validation.
            Undefined
        })

        js.setHidden("requestSubmit", fn("requestSubmit") { _, p ->
            val submitterArg = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
            val submitterEl = submitterArg?.let { registry.unwrapElement(it) }
            if (submitterArg != null && submitterEl == null) {
                throw JSError.JavaException("TypeError", "Failed to execute 'requestSubmit': parameter 1 is not of type 'HTMLElement'.")
            }
            if (submitterEl != null) {
                val isSubmitBtn = (submitterEl.lowerTagName == "button" || submitterEl.lowerTagName == "input") &&
                    WebFormInputValidator.resolveInputType(submitterEl) in setOf("submit", "image")
                if (!isSubmitBtn) {
                    throw JSError.JavaException("TypeError", "Failed to execute 'requestSubmit': The specified element is not a submit button.")
                }
                if (submitterEl.findOwningForm() !== formEl) {
                    throw JSError.JavaException("NotFoundError", "Failed to execute 'requestSubmit': The specified element is not owned by this form.")
                }
            }
            val skipValidation = formEl.hasAttribute("novalidate") || (submitterEl?.hasAttribute("formnovalidate") == true)
            if (!skipValidation && !validateFormControls()) {
                return@fn Undefined
            }
            events.dispatchSimpleEvent(
                targetKey = formEl,
                type = "submit",
                bubbles = true,
                cancelable = true
            ) { evt ->
                evt.set("submitter", submitterEl?.let { registry.wrapNode(it) } ?: Null)
            }
            Undefined
        })

        js.setHidden("reset", fn("reset") { _, _ ->
            val allowed = events.dispatchSimpleEvent(formEl, "reset", bubbles = true, cancelable = true)
            if (allowed) {
                for (c in collectFormElements(formEl)) {
                    when (c.lowerTagName) {
                        "input", "select", "textarea" -> WebFormInputValidator.resetElement(c)
                        "output" -> {
                            outputDirtyValues.remove(c)
                            outputDefaultValues[c]?.let { c.textContent = it }
                            events.onResetElement?.invoke(c)
                        }
                    }
                }
                engine.markDomTreeDirty()
            }
            Undefined
        })
    }

    private fun attachFieldSetApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("elements", fn("get_elements") { _, _ ->
            val list = ArrayList<WebDomElement>()
            fun walk(n: WebDomNode) {
                for (c in n.childNodes) {
                    if (c is WebDomElement) {
                        if (c.lowerTagName in LISTED_FORM_TAGS) list.add(c)
                        walk(c)
                    }
                }
            }
            walk(el)
            registry.wrapElementList(list)
        }, jsGlobal.NOOP)
        js.defineProperty("disabled", fn("get_disabled") { _, _ ->
            jsGlobal.wrap(el.hasAttribute("disabled"))
        }, fn("set_disabled") { _, p ->
            if (p.getOrNull(0)?.toBool() == true) el.setAttribute("disabled", "") else el.removeAttribute("disabled")
            engine.markDomTreeDirty()
            Undefined
        })
        defineStringAttrProp(el, js, "name")
        js.defineProperty("type", fn("get_type") { _, _ -> jsGlobal.wrap("fieldset") }, jsGlobal.NOOP)
        attachFormAndLabels(el, js)
        attachConstraintValidation(el, js)
    }

    private fun attachDataListApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("options", fn("get_options") { _, _ ->
            registry.wrapElementList(el.collectOptions())
        }, jsGlobal.NOOP)
    }

    private fun attachOutputApis(el: WebDomElement, js: GenericObject) {
        if (el !in outputDefaultValues) {
            outputDefaultValues[el] = el.textContent
        }
        js.defineProperty("type", fn("get_type") { _, _ -> jsGlobal.wrap("output") }, jsGlobal.NOOP)
        defineStringAttrProp(el, js, "name")
        js.defineProperty("defaultValue", fn("get_defaultValue") { _, _ ->
            jsGlobal.wrap(outputDefaultValues[el] ?: el.textContent)
        }, fn("set_defaultValue") { _, p ->
            val v = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            outputDefaultValues[el] = v
            if (el !in outputDirtyValues) {
                el.textContent = v
                engine.markDomTreeDirty()
            }
            Undefined
        })
        js.defineProperty("value", fn("get_value") { _, _ ->
            jsGlobal.wrap(el.textContent)
        }, fn("set_value") { _, p ->
            if (el !in outputDefaultValues) {
                outputDefaultValues[el] = el.textContent
            }
            outputDirtyValues.add(el)
            el.textContent = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            engine.markDomTreeDirty()
            Undefined
        })
        attachFormAndLabels(el, js)
        attachConstraintValidation(el, js)
    }

    private fun attachProgressApis(el: WebDomElement, js: GenericObject) {
        fun resolveMax(): Double =
            el.getAttribute("max")?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: 1.0

        fun resolveRawValue(): Double? =
            el.getAttribute("value")?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }

        js.defineProperty("max", fn("get_max") { _, _ ->
            jsGlobal.wrap(resolveMax())
        }, fn("set_max") { _, p ->
            val v = p.getOrNull(0)?.toDouble() ?: 1.0
            if (v.isFinite() && v > 0.0) {
                el.setAttribute("max", v.toString())
                engine.markDomTreeDirty()
            }
            Undefined
        })
        js.defineProperty("value", fn("get_value") { _, _ ->
            val max = resolveMax()
            val raw = resolveRawValue() ?: 0.0
            jsGlobal.wrap(raw.coerceIn(0.0, max))
        }, fn("set_value") { _, p ->
            val v = p.getOrNull(0)?.toDouble() ?: 0.0
            if (v.isFinite()) {
                el.setAttribute("value", v.coerceAtLeast(0.0).toString())
                engine.markDomTreeDirty()
            }
            Undefined
        })
        js.defineProperty("position", fn("get_position") { _, _ ->
            val raw = resolveRawValue()
            if (raw == null) jsGlobal.wrap(-1.0)
            else jsGlobal.wrap((raw / resolveMax()).coerceIn(0.0, 1.0))
        }, jsGlobal.NOOP)
        js.defineProperty("labels", fn("get_labels") { _, _ ->
            registry.wrapElementList(findLabelsForControl(el))
        }, jsGlobal.NOOP)
    }

    private fun attachMeterApis(el: WebDomElement, js: GenericObject) {
        fun resolveMin(): Double =
            el.getAttribute("min")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0

        fun resolveMax(min: Double): Double {
            val raw = el.getAttribute("max")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 1.0
            return if (raw >= min) raw else min
        }

        fun resolveLow(min: Double, max: Double): Double =
            (el.getAttribute("low")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: min).coerceIn(min, max)

        fun resolveHigh(min: Double, max: Double, low: Double): Double =
            (el.getAttribute("high")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: max).coerceIn(low, max)

        fun setFiniteAttr(attr: String, arg: BaseObject?) {
            val v = arg?.toDouble() ?: return
            if (v.isFinite()) {
                el.setAttribute(attr, v.toString())
                engine.markDomTreeDirty()
            }
        }

        js.defineProperty("min", fn("get_min") { _, _ -> jsGlobal.wrap(resolveMin()) },
            fn("set_min") { _, p -> setFiniteAttr("min", p.getOrNull(0)); Undefined })
        js.defineProperty("max", fn("get_max") { _, _ ->
            jsGlobal.wrap(resolveMax(resolveMin()))
        }, fn("set_max") { _, p -> setFiniteAttr("max", p.getOrNull(0)); Undefined })
        js.defineProperty("value", fn("get_value") { _, _ ->
            val min = resolveMin()
            val max = resolveMax(min)
            val v = el.getAttribute("value")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
            jsGlobal.wrap(v.coerceIn(min, max))
        }, fn("set_value") { _, p -> setFiniteAttr("value", p.getOrNull(0)); Undefined })
        js.defineProperty("low", fn("get_low") { _, _ ->
            val min = resolveMin()
            jsGlobal.wrap(resolveLow(min, resolveMax(min)))
        }, fn("set_low") { _, p -> setFiniteAttr("low", p.getOrNull(0)); Undefined })
        js.defineProperty("high", fn("get_high") { _, _ ->
            val min = resolveMin()
            val max = resolveMax(min)
            jsGlobal.wrap(resolveHigh(min, max, resolveLow(min, max)))
        }, fn("set_high") { _, p -> setFiniteAttr("high", p.getOrNull(0)); Undefined })
        js.defineProperty("optimum", fn("get_optimum") { _, _ ->
            val min = resolveMin()
            val max = resolveMax(min)
            val opt = el.getAttribute("optimum")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: ((min + max) / 2.0)
            jsGlobal.wrap(opt.coerceIn(min, max))
        }, fn("set_optimum") { _, p -> setFiniteAttr("optimum", p.getOrNull(0)); Undefined })
        js.defineProperty("labels", fn("get_labels") { _, _ ->
            registry.wrapElementList(findLabelsForControl(el))
        }, jsGlobal.NOOP)
    }

    private fun attachDetailsApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("open", fn("get_open") { _, _ ->
            jsGlobal.wrap(el.hasAttribute("open"))
        }, fn("set_open") { _, p ->
            val next = p.getOrNull(0)?.toBool() == true
            val prev = el.hasAttribute("open")
            if (next != prev) {
                if (next) el.setAttribute("open", "") else el.removeAttribute("open")
                engine.markDomTreeDirty()
                scheduler.setTimeout(0.0) {
                    events.dispatchSimpleEvent(el, "toggle", bubbles = false, cancelable = false)
                }
            }
            Undefined
        })
    }

    private fun attachDialogApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("open", fn("get_open") { _, _ ->
            jsGlobal.wrap(el.hasAttribute("open"))
        }, fn("set_open") { _, p ->
            val next = p.getOrNull(0)?.toBool() == true
            if (next) el.setAttribute("open", "") else {
                el.removeAttribute("open")
                el.removePluginAttachment("webview.dialogModal")
            }
            engine.markDomTreeDirty()
            Undefined
        })
        js.defineProperty("returnValue", fn("get_returnValue") { _, _ ->
            jsGlobal.wrap(dialogReturnValues[el].orEmpty())
        }, fn("set_returnValue") { _, p ->
            dialogReturnValues[el] = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            Undefined
        })
        js.setHidden("show", fn("show") { _, _ ->
            if (!el.hasAttribute("open")) {
                el.setPluginAttachment("webview.dialogModal", false)
                el.setAttribute("open", "")
                engine.markDomTreeDirty()
            }
            Undefined
        })
        js.setHidden("showModal", fn("showModal") { _, _ ->
            if (el.hasAttribute("open") && el.getPluginAttachment("webview.dialogModal") != true) {
                throw JSError.JavaException(
                    "InvalidStateError",
                    "Failed to execute 'showModal' on 'HTMLDialogElement': The element already has an 'open' attribute, and therefore cannot be opened modally."
                )
            }
            el.setPluginAttachment("webview.dialogModal", true)
            if (!el.hasAttribute("open")) {
                el.setAttribute("open", "")
            }
            engine.markDomTreeDirty()
            Undefined
        })
        js.setHidden("close", fn("close") { _, p ->
            val arg = p.getOrNull(0)
            if (arg != null && arg !== Undefined) {
                dialogReturnValues[el] = if (arg === Null) "" else arg.toString()
            }
            if (el.hasAttribute("open")) {
                el.removeAttribute("open")
                el.removePluginAttachment("webview.dialogModal")
                engine.markDomTreeDirty()
                events.dispatchSimpleEvent(el, "close", bubbles = false, cancelable = false)
            }
            Undefined
        })
    }

    private fun attachLabelApis(el: WebDomElement, js: GenericObject) {
        defineStringAttrProp(el, js, "htmlFor", "for")
        js.defineProperty("control", fn("get_control") { _, _ ->
            registry.wrapNodeOrNull(findLabelTargetControl(el))
        }, jsGlobal.NOOP)
        js.defineProperty("form", fn("get_form") { _, _ ->
            registry.wrapNodeOrNull(findLabelTargetControl(el)?.findOwningForm())
        }, jsGlobal.NOOP)
    }

    private fun attachSelectionApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("selectionStart", fn("get_selectionStart") { _, _ ->
            val pos = WebFormInputValidator.selectionStart(el)
            if (pos == null) Null else jsGlobal.wrap(pos.toDouble())
        }, fn("set_selectionStart") { _, p ->
            WebFormInputValidator.setSelectionStart(el, p.getOrNull(0)?.toInt() ?: 0)
            Undefined
        })
        js.defineProperty("selectionEnd", fn("get_selectionEnd") { _, _ ->
            val pos = WebFormInputValidator.selectionEnd(el)
            if (pos == null) Null else jsGlobal.wrap(pos.toDouble())
        }, fn("set_selectionEnd") { _, p ->
            WebFormInputValidator.setSelectionEnd(el, p.getOrNull(0)?.toInt() ?: 0)
            Undefined
        })
        js.defineProperty("selectionDirection", fn("get_selectionDirection") { _, _ ->
            val dir = WebFormInputValidator.selectionDirection(el)
            if (dir == null) Null else jsGlobal.wrap(dir)
        }, fn("set_selectionDirection") { _, p ->
            WebFormInputValidator.setSelectionDirection(el, p.getOrNull(0)?.toString().orEmpty())
            Undefined
        })
        js.setHidden("setSelectionRange", fn("setSelectionRange") { _, p ->
            val start = p.getOrNull(0)?.toInt() ?: 0
            val end = p.getOrNull(1)?.toInt() ?: start
            val dir = p.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "none"
            WebFormInputValidator.setSelectionRange(el, start, end, dir)
            Undefined
        })
        js.setHidden("setRangeText", fn("setRangeText") { _, p ->
            if (p.isEmpty()) {
                throw JSError.JavaException("TypeError", "Failed to execute 'setRangeText': 1 argument required, but only 0 present.")
            }
            val replacement = p[0].toString()
            val start = p.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toInt()
            val end = p.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }?.toInt()
            val mode = p.getOrNull(3)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "preserve"
            WebFormInputValidator.setRangeText(el, replacement, start, end, mode)
            engine.markDomTreeDirty()
            Undefined
        })
        js.setHidden("select", fn("select") { _, _ ->
            if (WebFormInputValidator.supportsSelection(el)) {
                val len = WebFormInputValidator.getValue(el).length
                WebFormInputValidator.setSelectionRange(el, 0, len, "none")
            }
            Undefined
        })
    }

    private fun attachFormOverrideAttrs(el: WebDomElement, js: GenericObject) {
        js.defineProperty("formAction", fn("get_formAction") { _, _ ->
            val raw = el.getAttribute("formaction")
            val docUrl = el.ownerDocument?.url ?: engine.document.url
            if (raw.isNullOrEmpty()) jsGlobal.wrap(docUrl)
            else jsGlobal.wrap(engine.resourceLoader.resolveUrl(raw, engine.resolveDocumentBaseUrl(docUrl)))
        }, fn("set_formAction") { _, p ->
            val v = p.getOrNull(0)
            if (v == null || v === Null || v === Undefined) el.removeAttribute("formaction")
            else el.setAttribute("formaction", v.toString())
            Undefined
        })
        js.defineProperty("formEnctype", fn("get_formEnctype") { _, _ ->
            val raw = el.getAttribute("formenctype")?.trim()?.lowercase()
            jsGlobal.wrap(if (raw != null && raw in VALID_ENCTYPES) raw else if (el.hasAttribute("formenctype")) "application/x-www-form-urlencoded" else "")
        }, fn("set_formEnctype") { _, p ->
            val v = p.getOrNull(0)
            if (v == null || v === Null || v === Undefined) el.removeAttribute("formenctype")
            else el.setAttribute("formenctype", v.toString())
            Undefined
        })
        js.defineProperty("formMethod", fn("get_formMethod") { _, _ ->
            val raw = el.getAttribute("formmethod")?.trim()?.lowercase()
            jsGlobal.wrap(if (raw != null && raw in VALID_METHODS) raw else if (el.hasAttribute("formmethod")) "get" else "")
        }, fn("set_formMethod") { _, p ->
            val v = p.getOrNull(0)
            if (v == null || v === Null || v === Undefined) el.removeAttribute("formmethod")
            else el.setAttribute("formmethod", v.toString())
            Undefined
        })
        defineBoolAttrProp(el, js, "formNoValidate", "formnovalidate")
        defineStringAttrProp(el, js, "formTarget", "formtarget")
    }

    private fun attachFormAndLabels(el: WebDomElement, js: GenericObject) {
        js.defineProperty("form", fn("get_form") { _, _ ->
            registry.wrapNodeOrNull(el.findOwningForm())
        }, jsGlobal.NOOP)
        js.defineProperty("labels", fn("get_labels") { _, _ ->
            val isHiddenInput = el.lowerTagName == "input" && WebFormInputValidator.resolveInputType(el) == "hidden"
            val labels = if (isHiddenInput) emptyList() else findLabelsForControl(el)
            registry.wrapElementList(labels)
        }, jsGlobal.NOOP)
    }

    private fun attachConstraintValidation(el: WebDomElement, js: GenericObject) {
        val validityObj = object : GenericObject(validityStateCtor.prototype(), jsGlobal) {
            override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                val f = WebFormInputValidator.evaluateValidity(el)
                val flag: Boolean? = when (key) {
                    "valueMissing" -> f.valueMissing
                    "typeMismatch" -> f.typeMismatch
                    "patternMismatch" -> f.patternMismatch
                    "tooLong" -> f.tooLong
                    "tooShort" -> f.tooShort
                    "rangeUnderflow" -> f.rangeUnderflow
                    "rangeOverflow" -> f.rangeOverflow
                    "stepMismatch" -> f.stepMismatch
                    "badInput" -> f.badInput
                    "customError" -> f.customError
                    "valid" -> f.valid
                    else -> null
                }
                if (flag != null) return jsGlobal.wrap(flag)
                return super.get(key, _this, or)
            }
        }
        js.defineProperty("validity", fn("get_validity") { _, _ -> validityObj }, jsGlobal.NOOP)
        js.defineProperty("willValidate", fn("get_willValidate") { _, _ ->
            jsGlobal.wrap(WebFormInputValidator.willValidate(el))
        }, jsGlobal.NOOP)
        js.defineProperty("validationMessage", fn("get_validationMessage") { _, _ ->
            jsGlobal.wrap(WebFormInputValidator.validationMessage(el))
        }, jsGlobal.NOOP)
        js.setHidden("setCustomValidity", fn("setCustomValidity") { _, p ->
            val msg = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            WebFormInputValidator.setCustomValidity(el, msg)
            Undefined
        })
        val checkFn = fn("checkValidity") { _, _ ->
            val ok = !WebFormInputValidator.willValidate(el) || WebFormInputValidator.evaluateValidity(el).valid
            if (!ok) {
                events.dispatchSimpleEvent(el, "invalid", bubbles = false, cancelable = true)
            }
            jsGlobal.wrap(ok)
        }
        js.setHidden("checkValidity", checkFn)
        js.setHidden("reportValidity", checkFn)
    }

    private fun resolveNamedFormItem(formEl: WebDomElement, name: String): BaseObject {
        if (name.isEmpty()) return Null
        val matching = collectFormElements(formEl).filter {
            it.id == name || it.getAttribute("name") == name
        }
        return when (matching.size) {
            0 -> Null
            1 -> registry.wrapNode(matching[0])
            else -> buildRadioNodeList(matching)
        }
    }

    private fun buildRadioNodeList(elements: List<WebDomElement>): GenericObject {
        val snapshot = elements.toList()
        return object : GenericObject(radioNodeListCtor.prototype(), jsGlobal) {
            init {
                setHidden("item", fn("item") { _, p ->
                    val idx = p.getOrNull(0)?.toInt() ?: -1
                    if (idx in snapshot.indices) registry.wrapNode(snapshot[idx]) else Null
                })
                defineProperty("value", fn("get_value") { _, _ ->
                    val checkedRadio = snapshot.firstOrNull {
                        it.lowerTagName == "input" &&
                            WebFormInputValidator.resolveInputType(it) == "radio" &&
                            it.checked
                    }
                    jsGlobal.wrap(checkedRadio?.let { WebFormInputValidator.getValue(it) }.orEmpty())
                }, fn("set_value") { _, p ->
                    val targetVal = p.getOrNull(0)?.toString().orEmpty()
                    for (item in snapshot) {
                        if (item.lowerTagName == "input" &&
                            WebFormInputValidator.resolveInputType(item) == "radio" &&
                            WebFormInputValidator.getValue(item) == targetVal
                        ) {
                            item.checked = true
                            engine.markDomTreeDirty()
                            break
                        }
                    }
                    Undefined
                })
                set(jsGlobal.Symbol.iteratorSymbol, fn("[Symbol.iterator]") { _, _ ->
                    NjsEs6Polyfills.createJsIterator(jsGlobal, snapshot.map { registry.wrapNode(it) as BaseObject })
                })
            }

            override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                if (key == "length") return jsGlobal.wrap(snapshot.size.toDouble())
                val idx = key.toIntOrNull()
                if (idx != null) return if (idx in snapshot.indices) registry.wrapNode(snapshot[idx]) else Undefined
                return super.get(key, _this, or)
            }

            override fun get(index: Int, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? =
                if (index in snapshot.indices) registry.wrapNode(snapshot[index]) else Undefined
        }
    }

    private fun collectFormElements(formEl: WebDomElement): List<WebDomElement> {
        val docRoot = formEl.ownerDocument?.documentElement
        val out = ArrayList<WebDomElement>()
        val seen = HashSet<WebDomElement>()
        fun walk(node: WebDomNode) {
            for (c in node.childNodes) {
                if (c is WebDomElement) {
                    if (c.lowerTagName in LISTED_FORM_TAGS &&
                        !(c.lowerTagName == "input" && WebFormInputValidator.resolveInputType(c) == "image") &&
                        c.findOwningForm() === formEl &&
                        seen.add(c)
                    ) {
                        out.add(c)
                    }
                    walk(c)
                }
            }
        }
        if (docRoot != null) walk(docRoot) else walk(formEl)
        return out
    }

    private fun findLabelTargetControl(labelEl: WebDomElement): WebDomElement? {
        val forId = labelEl.getAttribute("for")
        if (!forId.isNullOrEmpty()) {
            val match = labelEl.ownerDocument?.getElementById(forId) ?: return null
            if (match.lowerTagName in LABELABLE_TAGS &&
                !(match.lowerTagName == "input" && WebFormInputValidator.resolveInputType(match) == "hidden")
            ) {
                return match
            }
            return null
        }
        fun findFirst(node: WebDomNode): WebDomElement? {
            for (c in node.childNodes) {
                if (c is WebDomElement) {
                    if (c.lowerTagName in LABELABLE_TAGS &&
                        !(c.lowerTagName == "input" && WebFormInputValidator.resolveInputType(c) == "hidden")
                    ) {
                        return c
                    }
                    findFirst(c)?.let { return it }
                }
            }
            return null
        }
        return findFirst(labelEl)
    }

    private fun findLabelsForControl(controlEl: WebDomElement): List<WebDomElement> {
        val docRoot = controlEl.ownerDocument?.documentElement ?: return emptyList()
        val out = ArrayList<WebDomElement>()
        fun walk(node: WebDomNode) {
            for (c in node.childNodes) {
                if (c is WebDomElement) {
                    if (c.lowerTagName == "label" && findLabelTargetControl(c) === controlEl) {
                        out.add(c)
                    }
                    walk(c)
                }
            }
        }
        walk(docRoot)
        return out
    }

    private fun defineStringAttrProp(
        el: WebDomElement,
        js: GenericObject,
        propName: String,
        attrName: String = propName.lowercase()
    ) {
        js.defineProperty(propName, fn("get_$propName") { _, _ ->
            jsGlobal.wrap(el.getAttribute(attrName).orEmpty())
        }, fn("set_$propName") { _, p ->
            val v = p.getOrNull(0)
            if (v == null || v === Null || v === Undefined) el.removeAttribute(attrName)
            else el.setAttribute(attrName, v.toString())
            Undefined
        })
    }

    private fun defineResolvedUrlAttrProp(
        el: WebDomElement,
        js: GenericObject,
        propName: String,
        attrName: String = propName.lowercase()
    ) {
        js.defineProperty(propName, fn("get_$propName") { _, _ ->
            val raw = el.getAttribute(attrName)
            if (raw.isNullOrEmpty()) jsGlobal.wrap("")
            else jsGlobal.wrap(
                engine.resourceLoader.resolveUrl(raw, engine.resolveDocumentBaseUrl(el.ownerDocument?.url ?: engine.document.url))
            )
        }, fn("set_$propName") { _, p ->
            val v = p.getOrNull(0)
            if (v == null || v === Null || v === Undefined) el.removeAttribute(attrName)
            else el.setAttribute(attrName, v.toString())
            Undefined
        })
    }

    private fun defineBoolAttrProp(
        el: WebDomElement,
        js: GenericObject,
        propName: String,
        attrName: String = propName.lowercase()
    ) {
        js.defineProperty(propName, fn("get_$propName") { _, _ ->
            jsGlobal.wrap(el.hasAttribute(attrName))
        }, fn("set_$propName") { _, p ->
            if (p.getOrNull(0)?.toBool() == true) el.setAttribute(attrName, "")
            else el.removeAttribute(attrName)
            Undefined
        })
    }

    private fun defineIntLengthAttrProp(
        el: WebDomElement,
        js: GenericObject,
        propName: String,
        attrName: String
    ) {
        js.defineProperty(propName, fn("get_$propName") { _, _ ->
            val v = el.getAttribute(attrName)?.toIntOrNull()?.takeIf { it >= 0 } ?: -1
            jsGlobal.wrap(v.toDouble())
        }, fn("set_$propName") { _, p ->
            val v = p.getOrNull(0)?.toInt() ?: -1
            if (v < -1) {
                throw JSError.JavaException("IndexSizeError", "Failed to set '$propName': negative value ($v) is not allowed.")
            }
            if (v == -1) el.removeAttribute(attrName) else el.setAttribute(attrName, v.toString())
            Undefined
        })
    }

    private fun ensureElementConstructor(name: String, parentProto: BaseObject?): AbstractFunction {
        val existing = jsGlobal.get(name, Scopable.OR_NULL) as? AbstractFunction
        if (existing != null) return existing
        return illegalConstructor(name, parentProto)
    }

    private fun illegalConstructor(name: String, parentProto: BaseObject?): AbstractFunction =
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
            override fun name(): String = name
        }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
