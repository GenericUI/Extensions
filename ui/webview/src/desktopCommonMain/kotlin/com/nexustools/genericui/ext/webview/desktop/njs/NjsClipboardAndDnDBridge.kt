package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostClipboard
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Or
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

/**
 * Installs HTML5 Drag-and-Drop (`DataTransfer`, `DataTransferItem`, `DataTransferItemList`,
 * `DragEvent`) and Clipboard (`ClipboardEvent`, `ClipboardItem`, `navigator.clipboard`) APIs
 * onto an NJS worker runtime, backed by host IPC (`genericui.core.clipboard`) and
 * [NjsEditingAndSelectionBridge].
 */
class NjsClipboardAndDnDBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine,
    private val registry: NjsDomNodeRegistry,
    private val events: NjsDomEventSystem,
    private val scheduler: NjsEventScheduler,
    private val windowObj: GenericObject,
    private val editingBridge: NjsEditingAndSelectionBridge,
    private val onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
) {
    companion object {
        private const val DRAG_THRESHOLD_PX_SQ = 16.0 // 4px Euclidean drag threshold
        private val VALID_DROP_EFFECTS = setOf("none", "copy", "link", "move")
        private val VALID_EFFECT_ALLOWED = setOf(
            "none", "copy", "copyLink", "copyMove", "link",
            "linkMove", "move", "all", "uninitialized"
        )
    }

    private data class DataEntry(
        val kind: String,
        val type: String,
        var stringData: String? = null,
        val fileObj: GenericObject? = null
    )

    private class DataTransferModel {
        val entries = ArrayList<DataEntry>()
        var dropEffect: String = "none"
        var effectAllowed: String = "uninitialized"
        var protectedMode: Boolean = false
        var readOnlyMode: Boolean = false
        var dragImageElement: WebDomElement? = null
        var dragImageX: Double = 0.0
        var dragImageY: Double = 0.0
    }

    private class ClipboardItemModel(
        val representations: LinkedHashMap<String, BaseObject>,
        val presentationStyle: String = "unspecified"
    )

    private val jsToDataTransfer = LinkedHashMap<BaseObject, DataTransferModel>()
    private val jsToClipboardItem = LinkedHashMap<BaseObject, ClipboardItemModel>()

    private lateinit var dataTransferCtor: AbstractFunction
    private lateinit var dataTransferItemCtor: AbstractFunction
    private lateinit var dataTransferItemListCtor: AbstractFunction
    private lateinit var dragEventCtor: AbstractFunction
    private lateinit var clipboardEventCtor: AbstractFunction
    private lateinit var clipboardItemCtor: AbstractFunction
    private lateinit var clipboardCtor: AbstractFunction

    // Worker-side fallback & rich clipboard item mirror
    private var localClipboardMirror: String = ""
    private var localClipboardItemsMirror: List<ClipboardItemModel> = emptyList()

    // Pointer Drag-and-Drop state
    private var candidateElement: WebDomElement? = null
    private var pointerStartX: Double = 0.0
    private var pointerStartY: Double = 0.0
    private var dragActive: Boolean = false
    private var activeDataTransfer: DataTransferModel? = null
    private var activeDataTransferJs: GenericObject? = null
    private var currentDragTarget: WebDomElement? = null
    private var lastDragOverAllowedDrop: Boolean = false

    fun install() {
        installDataTransferTypes()
        installDragAndClipboardEventConstructors()
        installClipboardItemAndNavigatorClipboard()
        editingBridge.onClipboardCommand = { kind ->
            handleClipboardAction(kind, engine.document.activeElement)
        }
    }

    fun resetForNewDocument() {
        candidateElement = null
        dragActive = false
        activeDataTransfer = null
        activeDataTransferJs = null
        currentDragTarget = null
        lastDragOverAllowedDrop = false
        jsToDataTransfer.clear()
        jsToClipboardItem.clear()
    }

    // -------------------------------------------------------------------------
    // Pointer Drag-and-Drop Controller
    // -------------------------------------------------------------------------

    fun onPointerDown(x: Double, y: Double, button: Int, hitElement: WebDomElement?) {
        if (button != 0) {
            candidateElement = null
            dragActive = false
            return
        }
        candidateElement = findDraggableAncestor(hitElement)
        pointerStartX = x
        pointerStartY = y
        dragActive = false
        activeDataTransfer = null
        activeDataTransferJs = null
        currentDragTarget = null
        lastDragOverAllowedDrop = false
    }

    fun onPointerMove(x: Double, y: Double, button: Int, hitElement: WebDomElement?): Boolean {
        val source = candidateElement ?: return false
        if (!dragActive) {
            val dx = x - pointerStartX
            val dy = y - pointerStartY
            if (dx * dx + dy * dy < DRAG_THRESHOLD_PX_SQ) {
                return false
            }
            val model = DataTransferModel().apply {
                effectAllowed = "all"
                dropEffect = "none"
                protectedMode = false
                readOnlyMode = false
            }
            val dtJs = wrapDataTransfer(model)
            val dragStartAllowed = dispatchDragEvent(
                target = source,
                type = "dragstart",
                bubbles = true,
                cancelable = true,
                x = x,
                y = y,
                button = button,
                dataTransferJs = dtJs,
                relatedTarget = null
            )
            if (!dragStartAllowed) {
                candidateElement = null
                dragActive = false
                return false
            }
            dragActive = true
            activeDataTransfer = model
            activeDataTransferJs = dtJs
        }

        val dtModel = activeDataTransfer ?: return false
        val dtJs = activeDataTransferJs ?: return false
        dtModel.protectedMode = true
        dtModel.readOnlyMode = true

        dispatchDragEvent(
            target = source,
            type = "drag",
            bubbles = true,
            cancelable = true,
            x = x,
            y = y,
            button = button,
            dataTransferJs = dtJs,
            relatedTarget = null
        )

        val dropTarget = hitElement ?: engine.document.body ?: engine.document.documentElement
        if (dropTarget != null && dropTarget !== currentDragTarget) {
            val prevTarget = currentDragTarget
            dispatchDragEvent(
                target = dropTarget,
                type = "dragenter",
                bubbles = true,
                cancelable = true,
                x = x,
                y = y,
                button = button,
                dataTransferJs = dtJs,
                relatedTarget = prevTarget
            )
            if (prevTarget != null) {
                dispatchDragEvent(
                    target = prevTarget,
                    type = "dragleave",
                    bubbles = true,
                    cancelable = false,
                    x = x,
                    y = y,
                    button = button,
                    dataTransferJs = dtJs,
                    relatedTarget = dropTarget
                )
            }
            currentDragTarget = dropTarget
        }

        if (dropTarget != null) {
            val notPrevented = dispatchDragEvent(
                target = dropTarget,
                type = "dragover",
                bubbles = true,
                cancelable = true,
                x = x,
                y = y,
                button = button,
                dataTransferJs = dtJs,
                relatedTarget = null
            )
            lastDragOverAllowedDrop = !notPrevented
        } else {
            lastDragOverAllowedDrop = false
        }
        return true
    }

    fun onPointerUp(x: Double, y: Double, button: Int, hitElement: WebDomElement?): Boolean {
        val source = candidateElement
        if (!dragActive || source == null) {
            candidateElement = null
            dragActive = false
            return false
        }
        val dtModel = activeDataTransfer
        val dtJs = activeDataTransferJs
        val target = hitElement ?: currentDragTarget ?: engine.document.body ?: engine.document.documentElement

        if (dtModel != null && dtJs != null) {
            if (lastDragOverAllowedDrop && target != null) {
                dtModel.protectedMode = false
                dtModel.readOnlyMode = true
                if (dtModel.dropEffect == "none") {
                    dtModel.dropEffect = when (dtModel.effectAllowed) {
                        "move" -> "move"
                        "link" -> "link"
                        else -> "copy"
                    }
                }
                val dropNotPrevented = dispatchDragEvent(
                    target = target,
                    type = "drop",
                    bubbles = true,
                    cancelable = true,
                    x = x,
                    y = y,
                    button = button,
                    dataTransferJs = dtJs,
                    relatedTarget = null
                )
                if (dropNotPrevented && editingBridge.isElementEditable(target)) {
                    val droppedText = dtModel.entries.firstOrNull { it.kind == "string" && it.type == "text/plain" }?.stringData
                    if (!droppedText.isNullOrEmpty()) {
                        editingBridge.insertTextAtSelection(droppedText)
                    }
                }
            } else {
                dtModel.dropEffect = "none"
                currentDragTarget?.let { prev ->
                    dispatchDragEvent(
                        target = prev,
                        type = "dragleave",
                        bubbles = true,
                        cancelable = false,
                        x = x,
                        y = y,
                        button = button,
                        dataTransferJs = dtJs,
                        relatedTarget = null
                    )
                }
            }

            dtModel.protectedMode = true
            dispatchDragEvent(
                target = source,
                type = "dragend",
                bubbles = true,
                cancelable = false,
                x = x,
                y = y,
                button = button,
                dataTransferJs = dtJs,
                relatedTarget = null
            )
        }

        candidateElement = null
        dragActive = false
        activeDataTransfer = null
        activeDataTransferJs = null
        currentDragTarget = null
        lastDragOverAllowedDrop = false
        return true
    }

    // -------------------------------------------------------------------------
    // Clipboard Actions & Shortcuts
    // -------------------------------------------------------------------------

    fun handleKeyShortcut(
        focusedElement: WebDomElement?,
        key: String,
        ctrl: Boolean,
        shift: Boolean,
        alt: Boolean,
        meta: Boolean
    ): Boolean {
        if (!(ctrl || meta) || alt || shift) return false
        return when (key.lowercase()) {
            "c" -> handleClipboardAction("copy", focusedElement)
            "x" -> handleClipboardAction("cut", focusedElement)
            "v" -> handleClipboardAction("paste", focusedElement)
            else -> false
        }
    }

    fun handleClipboardAction(kind: String, focusedElement: WebDomElement?): Boolean {
        val normKind = kind.trim().lowercase()
        if (normKind != "copy" && normKind != "cut" && normKind != "paste") return false
        val target = focusedElement ?: engine.document.activeElement ?: engine.document.body ?: engine.document.documentElement
            ?: return false

        val dtModel = DataTransferModel()
        val dtJs = wrapDataTransfer(dtModel)

        when (normKind) {
            "copy", "cut" -> {
                val selected = editingBridge.readSelectedText()
                if (selected.isNotEmpty()) {
                    dtModel.entries.add(DataEntry("string", "text/plain", selected))
                }
                val notPrevented = dispatchClipboardEvent(target, normKind, dtJs)
                val payloadText = dtModel.entries.firstOrNull { it.kind == "string" && it.type == "text/plain" }?.stringData
                if (payloadText != null) {
                    writeClipboardTextViaIpc(payloadText)
                }
                if (normKind == "cut" && notPrevented) {
                    editingBridge.deleteSelectedRange()
                }
                return true
            }
            "paste" -> {
                val clipText = readClipboardTextViaIpc().orEmpty()
                if (clipText.isNotEmpty()) {
                    dtModel.entries.add(DataEntry("string", "text/plain", clipText))
                }
                dtModel.readOnlyMode = true
                val notPrevented = dispatchClipboardEvent(target, "paste", dtJs)
                if (notPrevented) {
                    val toInsert = dtModel.entries.firstOrNull { it.kind == "string" && it.type == "text/plain" }?.stringData.orEmpty()
                    if (toInsert.isNotEmpty()) {
                        editingBridge.insertTextAtSelection(toInsert)
                    }
                }
                return true
            }
        }
        return false
    }

    // -------------------------------------------------------------------------
    // DataTransfer / DataTransferItem / DataTransferItemList
    // -------------------------------------------------------------------------

    private fun installDataTransferTypes() {
        dataTransferItemCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
            override fun construct(vararg params: BaseObject): BaseObject {
                throw JSError.JavaException("TypeError", "Illegal constructor")
            }
            override fun name(): String = "DataTransferItem"
        }

        dataTransferItemListCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
            override fun construct(vararg params: BaseObject): BaseObject {
                throw JSError.JavaException("TypeError", "Illegal constructor")
            }
            override fun name(): String = "DataTransferItemList"
        }

        dataTransferCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject = wrapDataTransfer(DataTransferModel())
            override fun name(): String = "DataTransfer"
        }

        val dtProto = dataTransferCtor.prototype() as GenericObject
        defineAccessor(dtProto, "dropEffect", fn("get_dropEffect") { _this, _ ->
            jsGlobal.wrap(requireDataTransfer(_this, "dropEffect").dropEffect)
        }, fn("set_dropEffect") { _this, p ->
            val model = requireDataTransfer(_this, "dropEffect")
            val v = p.getOrNull(0)?.toString().orEmpty()
            if (v in VALID_DROP_EFFECTS) model.dropEffect = v
            Undefined
        })
        defineAccessor(dtProto, "effectAllowed", fn("get_effectAllowed") { _this, _ ->
            jsGlobal.wrap(requireDataTransfer(_this, "effectAllowed").effectAllowed)
        }, fn("set_effectAllowed") { _this, p ->
            val model = requireDataTransfer(_this, "effectAllowed")
            val v = p.getOrNull(0)?.toString().orEmpty()
            if (v in VALID_EFFECT_ALLOWED) model.effectAllowed = v
            Undefined
        })
        defineAccessor(dtProto, "types", fn("get_types") { _this, _ ->
            val model = requireDataTransfer(_this, "types")
            val types = ArrayList<BaseObject?>()
            var hasFiles = false
            for (e in model.entries) {
                if (e.kind == "file") {
                    hasFiles = true
                } else if (types.none { it?.toString() == e.type }) {
                    types.add(jsGlobal.wrap(e.type))
                }
            }
            if (hasFiles) types.add(jsGlobal.wrap("Files"))
            GenericArray(jsGlobal, jsGlobal.Array, types.toTypedArray())
        })
        defineAccessor(dtProto, "files", fn("get_files") { _this, _ ->
            val model = requireDataTransfer(_this, "files")
            val fileList = model.entries.mapNotNull { if (it.kind == "file") it.fileObj else null }
            GenericArray(jsGlobal, jsGlobal.Array, fileList.map { it as BaseObject? }.toTypedArray()).apply {
                setHidden("item", fn("item") { listThis, p ->
                    val idx = p.getOrNull(0)?.toInt() ?: -1
                    val arr = listThis as? AbstractArray<*>
                    val len = arr?.get("length")?.toInt() ?: 0
                    if (arr != null && idx in 0 until len) arr.get(idx, Scopable.OR_NULL) ?: Null else Null
                })
            }
        })
        defineAccessor(dtProto, "items", fn("get_items") { _this, _ ->
            buildDataTransferItemList(requireDataTransfer(_this, "items"))
        })
        dtProto.setHidden("setData", fn("setData") { _this, p ->
            val model = requireDataTransfer(_this, "setData")
            if (model.protectedMode || model.readOnlyMode) return@fn Undefined
            val format = normalizeDataFormat(p.getOrNull(0)?.toString().orEmpty())
            val data = p.getOrNull(1)?.toString().orEmpty()
            model.entries.removeAll { it.kind == "string" && it.type == format }
            model.entries.add(DataEntry("string", format, stringData = data))
            Undefined
        })
        dtProto.setHidden("getData", fn("getData") { _this, p ->
            val model = requireDataTransfer(_this, "getData")
            if (model.protectedMode) return@fn jsGlobal.wrap("")
            val format = normalizeDataFormat(p.getOrNull(0)?.toString().orEmpty())
            val value = model.entries.firstOrNull { it.kind == "string" && it.type == format }?.stringData.orEmpty()
            jsGlobal.wrap(value)
        })
        dtProto.setHidden("clearData", fn("clearData") { _this, p ->
            val model = requireDataTransfer(_this, "clearData")
            if (model.protectedMode || model.readOnlyMode) return@fn Undefined
            val arg = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()
            if (arg == null) {
                model.entries.removeAll { it.kind == "string" }
            } else {
                val format = normalizeDataFormat(arg)
                model.entries.removeAll { it.kind == "string" && it.type == format }
            }
            Undefined
        })
        dtProto.setHidden("setDragImage", fn("setDragImage") { _this, p ->
            val model = requireDataTransfer(_this, "setDragImage")
            model.dragImageElement = registry.unwrapElement(p.getOrNull(0))
            model.dragImageX = p.getOrNull(1)?.toDouble() ?: 0.0
            model.dragImageY = p.getOrNull(2)?.toDouble() ?: 0.0
            Undefined
        })

        windowObj.setHidden("DataTransfer", dataTransferCtor)
        jsGlobal.setHidden("DataTransfer", dataTransferCtor)
        windowObj.setHidden("DataTransferItem", dataTransferItemCtor)
        jsGlobal.setHidden("DataTransferItem", dataTransferItemCtor)
        windowObj.setHidden("DataTransferItemList", dataTransferItemListCtor)
        jsGlobal.setHidden("DataTransferItemList", dataTransferItemListCtor)
    }

    private fun wrapDataTransfer(model: DataTransferModel): GenericObject {
        val obj = GenericObject(dataTransferCtor, jsGlobal)
        jsToDataTransfer[obj] = model
        return obj
    }

    private fun requireDataTransfer(obj: BaseObject?, method: String): DataTransferModel {
        if (obj == null) throwDomException("TypeError", "Invalid DataTransfer receiver in $method")
        return jsToDataTransfer[obj] ?: throwDomException("TypeError", "Illegal invocation in DataTransfer.$method")
    }

    private fun buildDataTransferItem(entry: DataEntry, model: DataTransferModel): GenericObject {
        val item = GenericObject(dataTransferItemCtor, jsGlobal)
        item.defineProperty("kind", fn("get_kind") { _, _ -> jsGlobal.wrap(entry.kind) }, jsGlobal.NOOP)
        item.defineProperty("type", fn("get_type") { _, _ -> jsGlobal.wrap(entry.type) }, jsGlobal.NOOP)
        item.setHidden("getAsString", fn("getAsString") { _, p ->
            val cb = p.getOrNull(0) as? BaseFunction ?: return@fn Undefined
            if (!model.protectedMode && entry.kind == "string") {
                val str = entry.stringData.orEmpty()
                scheduler.queueMicrotask {
                    cb.call(Undefined, jsGlobal.wrap(str))
                }
            }
            Undefined
        })
        item.setHidden("getAsFile", fn("getAsFile") { _, _ ->
            if (!model.protectedMode && entry.kind == "file") entry.fileObj ?: Null else Null
        })
        return item
    }

    private fun buildDataTransferItemList(model: DataTransferModel): GenericObject {
        return object : GenericObject(dataTransferItemListCtor, jsGlobal) {
            init {
                defineProperty("length", fn("get_length") { _, _ ->
                    jsGlobal.wrap(model.entries.size.toDouble())
                }, jsGlobal.NOOP)
                setHidden("add", fn("add") { _, p ->
                    if (model.protectedMode || model.readOnlyMode) return@fn Null
                    val arg0 = p.getOrNull(0) ?: return@fn Null
                    val arg1 = p.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    val entry = if (arg1 != null) {
                        val fmt = normalizeDataFormat(arg1)
                        model.entries.removeAll { it.kind == "string" && it.type == fmt }
                        DataEntry("string", fmt, stringData = arg0.toString())
                    } else if (arg0 is GenericObject) {
                        val mime = arg0.get("type", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                        DataEntry("file", mime, fileObj = arg0)
                    } else {
                        return@fn Null
                    }
                    model.entries.add(entry)
                    buildDataTransferItem(entry, model)
                })
                setHidden("remove", fn("remove") { _, p ->
                    if (model.protectedMode || model.readOnlyMode) return@fn Undefined
                    val idx = p.getOrNull(0)?.toInt() ?: -1
                    if (idx in model.entries.indices) {
                        model.entries.removeAt(idx)
                    }
                    Undefined
                })
                setHidden("clear", fn("clear") { _, _ ->
                    if (!model.protectedMode && !model.readOnlyMode) {
                        model.entries.clear()
                    }
                    Undefined
                })
                set(jsGlobal.Symbol.iteratorSymbol, fn("iterator") { _, _ ->
                    val items = model.entries.map { buildDataTransferItem(it, model) }
                    NjsEs6Polyfills.createJsIterator(jsGlobal, items)
                })
            }

            override fun get(index: Int, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                val entry = model.entries.getOrNull(index) ?: return Undefined
                return buildDataTransferItem(entry, model)
            }

            override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                val idx = key.toIntOrNull()
                if (idx != null) {
                    val entry = model.entries.getOrNull(idx) ?: return Undefined
                    return buildDataTransferItem(entry, model)
                }
                return super.get(key, _this, or)
            }
        }
    }

    private fun normalizeDataFormat(raw: String): String {
        val lower = raw.trim().lowercase()
        return when (lower) {
            "text" -> "text/plain"
            "url" -> "text/uri-list"
            else -> lower
        }
    }

    // -------------------------------------------------------------------------
    // DragEvent & ClipboardEvent
    // -------------------------------------------------------------------------

    private fun installDragAndClipboardEventConstructors() {
        val mouseEventCtor = jsGlobal.get("MouseEvent", Scopable.OR_NULL) as? BaseFunction
        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction

        dragEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                mouseEventCtor?.prototype()?.let { (prototype() as? GenericObject)?.setPrototypeOf(it) }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val type = params.getOrNull(0)?.toString().orEmpty()
                val initDict = params.getOrNull(1)
                val evt = (mouseEventCtor?.construct(jsGlobal.wrap(type), initDict ?: Undefined) as? GenericObject)
                    ?: GenericObject(this, jsGlobal)
                evt.setPrototypeOf(this.prototype())
                val dt = initDict?.get("dataTransfer", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } ?: Null
                evt.set("dataTransfer", dt)
                return evt
            }
            override fun name(): String = "DragEvent"
        }

        clipboardEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                eventCtor?.prototype()?.let { (prototype() as? GenericObject)?.setPrototypeOf(it) }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val type = params.getOrNull(0)?.toString().orEmpty()
                val initDict = params.getOrNull(1)
                val evt = (eventCtor?.construct(jsGlobal.wrap(type), initDict ?: Undefined) as? GenericObject)
                    ?: GenericObject(this, jsGlobal)
                evt.setPrototypeOf(this.prototype())
                val cd = initDict?.get("clipboardData", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } ?: Null
                evt.set("clipboardData", cd)
                return evt
            }
            override fun name(): String = "ClipboardEvent"
        }

        windowObj.setHidden("DragEvent", dragEventCtor)
        jsGlobal.setHidden("DragEvent", dragEventCtor)
        windowObj.setHidden("ClipboardEvent", clipboardEventCtor)
        jsGlobal.setHidden("ClipboardEvent", clipboardEventCtor)
    }

    private fun dispatchDragEvent(
        target: WebDomElement,
        type: String,
        bubbles: Boolean,
        cancelable: Boolean,
        x: Double,
        y: Double,
        button: Int,
        dataTransferJs: GenericObject,
        relatedTarget: WebDomElement?
    ): Boolean {
        val initDict = GenericObject(jsGlobal).apply {
            set("bubbles", jsGlobal.wrap(bubbles))
            set("cancelable", jsGlobal.wrap(cancelable))
            set("composed", jsGlobal.wrap(true))
            set("clientX", jsGlobal.wrap(x))
            set("clientY", jsGlobal.wrap(y))
            set("pageX", jsGlobal.wrap(x))
            set("pageY", jsGlobal.wrap(y))
            set("screenX", jsGlobal.wrap(x))
            set("screenY", jsGlobal.wrap(y))
            set("button", jsGlobal.wrap(button.toDouble()))
            set("dataTransfer", dataTransferJs)
        }
        val evt = (dragEventCtor.construct(jsGlobal.wrap(type), initDict) as? GenericObject) ?: return true
        evt.set("isTrusted", jsGlobal.wrap(true))
        if (relatedTarget != null) {
            evt.set("relatedTarget", registry.wrapNode(relatedTarget))
        }
        return events.dispatchEventObject(target, evt)
    }

    private fun dispatchClipboardEvent(
        target: WebDomElement,
        type: String,
        clipboardDataJs: GenericObject
    ): Boolean {
        val initDict = GenericObject(jsGlobal).apply {
            set("bubbles", jsGlobal.wrap(true))
            set("cancelable", jsGlobal.wrap(true))
            set("composed", jsGlobal.wrap(true))
            set("clipboardData", clipboardDataJs)
        }
        val evt = (clipboardEventCtor.construct(jsGlobal.wrap(type), initDict) as? GenericObject) ?: return true
        evt.set("isTrusted", jsGlobal.wrap(true))
        return events.dispatchEventObject(target, evt)
    }

    // -------------------------------------------------------------------------
    // ClipboardItem & navigator.clipboard (Async IPC)
    // -------------------------------------------------------------------------

    private fun installClipboardItemAndNavigatorClipboard() {
        clipboardItemCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val itemsArg = params.getOrNull(0) as? GenericObject
                    ?: throw JSError.JavaException("TypeError", "ClipboardItem requires an items record")
                val opts = params.getOrNull(1)
                val style = opts?.get("presentationStyle", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "unspecified"
                val reps = LinkedHashMap<String, BaseObject>()
                for (k in itemsArg.keys()) {
                    val v = itemsArg.get(k, Scopable.OR_NULL)
                    if (v != null && v !== Undefined && v !== Null) {
                        reps[k] = v
                    }
                }
                if (reps.isEmpty()) {
                    throw JSError.JavaException("TypeError", "ClipboardItem requires at least one entry")
                }
                return wrapClipboardItem(ClipboardItemModel(reps, style))
            }
            override fun name(): String = "ClipboardItem"
        }

        val itemProto = clipboardItemCtor.prototype() as GenericObject
        defineAccessor(itemProto, "types", fn("get_types") { _this, _ ->
            val model = requireClipboardItem(_this, "types")
            GenericArray(jsGlobal, jsGlobal.Array, model.representations.keys.map { jsGlobal.wrap(it) as BaseObject? }.toTypedArray())
        })
        defineAccessor(itemProto, "presentationStyle", fn("get_presentationStyle") { _this, _ ->
            jsGlobal.wrap(requireClipboardItem(_this, "presentationStyle").presentationStyle)
        })
        itemProto.setHidden("getType", fn("getType") { _this, p ->
            val model = requireClipboardItem(_this, "getType")
            val mime = p.getOrNull(0)?.toString().orEmpty()
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val rawVal = model.representations[mime]
            if (rawVal == null) {
                promise.reject(createDomException("NotFoundError", "MIME type '$mime' not found in ClipboardItem"))
                return@fn promise
            }
            resolveToBlobAsync(rawVal, mime) { blob, err ->
                if (err != null) promise.reject(err)
                else promise.resolve(blob ?: createBlob(mime, ""))
            }
            promise
        })

        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        clipboardCtor = object : AbstractFunction(jsGlobal) {
            init {
                eventTargetProto?.let { (prototype() as? GenericObject)?.setPrototypeOf(it) }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
            override fun construct(vararg params: BaseObject): BaseObject {
                throw JSError.JavaException("TypeError", "Illegal constructor")
            }
            override fun name(): String = "Clipboard"
        }

        val clipboardObj = GenericObject(clipboardCtor, jsGlobal)
        events.attachEventTargetMethods(clipboardObj, clipboardObj)

        clipboardObj.setHidden("writeText", fn("writeText") { _, p ->
            val text = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val ok = writeClipboardTextViaIpc(text)
            localClipboardItemsMirror = emptyList()
            if (ok) {
                promise.resolve(Undefined)
            } else {
                promise.reject(createDomException("NotAllowedError", "Failed writing text to OS clipboard"))
            }
            promise
        })

        clipboardObj.setHidden("readText", fn("readText") { _, _ ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val text = readClipboardTextViaIpc()
            promise.resolve(jsGlobal.wrap(text.orEmpty()))
            promise
        })

        clipboardObj.setHidden("write", fn("write") { _, p ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val dataArg = p.getOrNull(0)
            if (dataArg == null || dataArg === Undefined || dataArg === Null) {
                promise.reject(createDomException("TypeError", "navigator.clipboard.write requires ClipboardItems"))
                return@fn promise
            }
            val models = ArrayList<ClipboardItemModel>()
            if (dataArg is AbstractArray<*>) {
                val len = dataArg.get("length").toInt().coerceAtLeast(0)
                for (i in 0 until len) {
                    val elem = dataArg.get(i, Scopable.OR_NULL)
                    val model = elem?.let { jsToClipboardItem[it] }
                    if (model != null) models.add(model)
                }
            } else {
                val len = dataArg.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0
                for (i in 0 until len) {
                    val elem = dataArg.get(i, Scopable.OR_NULL)
                    val model = elem?.let { jsToClipboardItem[it] }
                    if (model != null) models.add(model)
                }
            }
            localClipboardItemsMirror = models
            val plainEntry = models.firstOrNull()?.representations?.get("text/plain")
            if (plainEntry == null) {
                promise.resolve(Undefined)
                return@fn promise
            }
            resolveToBlobAsync(plainEntry, "text/plain") { blob, err ->
                if (err != null) {
                    promise.reject(err)
                } else {
                    extractBlobTextAsync(blob) { text ->
                        writeClipboardTextViaIpc(text)
                        promise.resolve(Undefined)
                    }
                }
            }
            promise
        })

        clipboardObj.setHidden("read", fn("read") { _, _ ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val osText = readClipboardTextViaIpc().orEmpty()
            val outItems = if (localClipboardItemsMirror.isNotEmpty() && osText == localClipboardMirror) {
                localClipboardItemsMirror.map { wrapClipboardItem(it) as BaseObject? }
            } else if (osText.isNotEmpty()) {
                val reps = linkedMapOf<String, BaseObject>("text/plain" to createBlob("text/plain", osText))
                listOf(wrapClipboardItem(ClipboardItemModel(reps)) as BaseObject?)
            } else {
                emptyList()
            }
            promise.resolve(GenericArray(jsGlobal, jsGlobal.Array, outItems.toTypedArray()))
            promise
        })

        windowObj.setHidden("ClipboardItem", clipboardItemCtor)
        jsGlobal.setHidden("ClipboardItem", clipboardItemCtor)
        windowObj.setHidden("Clipboard", clipboardCtor)
        jsGlobal.setHidden("Clipboard", clipboardCtor)

        val navObj = (windowObj.get("navigator", Scopable.OR_NULL) as? GenericObject)
            ?: GenericObject(jsGlobal).also {
                windowObj.setHidden("navigator", it)
                jsGlobal.setHidden("navigator", it)
            }
        navObj.defineProperty("clipboard", fn("get_clipboard") { _, _ -> clipboardObj }, jsGlobal.NOOP)
    }

    private fun wrapClipboardItem(model: ClipboardItemModel): GenericObject {
        val obj = GenericObject(clipboardItemCtor, jsGlobal)
        jsToClipboardItem[obj] = model
        return obj
    }

    private fun requireClipboardItem(obj: BaseObject?, method: String): ClipboardItemModel {
        if (obj == null) throwDomException("TypeError", "Invalid ClipboardItem receiver in $method")
        return jsToClipboardItem[obj] ?: throwDomException("TypeError", "Illegal invocation in ClipboardItem.$method")
    }

    private fun resolveToBlobAsync(
        value: BaseObject,
        mime: String,
        onComplete: (BaseObject?, BaseObject?) -> Unit
    ) {
        val thenFn = value.get("then", Scopable.OR_NULL) as? BaseFunction
        if (thenFn != null) {
            thenFn.call(value, fn("onClipVal") { _, args ->
                val resolved = args.getOrNull(0) ?: Undefined
                val blob = if (resolved is GenericObject && resolved.get("text", Scopable.OR_NULL) is BaseFunction) {
                    resolved
                } else {
                    createBlob(mime, resolved.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty())
                }
                onComplete(blob, null)
                Undefined
            }, fn("onClipErr") { _, args ->
                onComplete(null, args.getOrNull(0) ?: createDomException("DataError", "ClipboardItem promise rejected"))
                Undefined
            })
            return
        }
        val blob = if (value is GenericObject && value.get("text", Scopable.OR_NULL) is BaseFunction) {
            value
        } else {
            createBlob(mime, value.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty())
        }
        onComplete(blob, null)
    }

    private fun extractBlobTextAsync(blob: BaseObject?, onText: (String) -> Unit) {
        if (blob == null) {
            onText("")
            return
        }
        val textFn = blob.get("text", Scopable.OR_NULL) as? BaseFunction
        if (textFn != null) {
            val res = textFn.call(blob)
            val thenFn = res.get("then", Scopable.OR_NULL) as? BaseFunction
            if (thenFn != null) {
                thenFn.call(res, fn("onBlobTxt") { _, a ->
                    onText(a.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty())
                    Undefined
                })
                return
            }
            onText(res.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty())
            return
        }
        onText(blob.toString())
    }

    private fun createBlob(mime: String, content: String): GenericObject {
        val blobCtor = jsGlobal.get("Blob", Scopable.OR_NULL) as? BaseFunction
        if (blobCtor != null) {
            val parts = GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap(content)))
            val opts = GenericObject(jsGlobal).apply { set("type", jsGlobal.wrap(mime)) }
            (blobCtor.construct(parts, opts) as? GenericObject)?.let { return it }
        }
        return GenericObject(jsGlobal).apply {
            setHidden("type", jsGlobal.wrap(mime))
            setHidden("size", jsGlobal.wrap(content.encodeToByteArray().size.toDouble()))
            setHidden("text", fn("text") { _, _ ->
                JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(jsGlobal.wrap(content)) }
            })
        }
    }

    // -------------------------------------------------------------------------
    // IPC & DOM helpers
    // -------------------------------------------------------------------------

    private fun writeClipboardTextViaIpc(text: String): Boolean {
        localClipboardMirror = text
        val reqPayload = BinaryValue.ofObject(linkedMapOf("text" to BinaryValue.ofString(text)))
        val reply = onHostPluginRequest(WebViewHostClipboard.PLUGIN_ID, WebViewHostClipboard.CMD_WRITE_TEXT, reqPayload)
            ?: return true
        return reply["ok"]?.asBoolean(true) ?: true
    }

    private fun readClipboardTextViaIpc(): String? {
        val reply = onHostPluginRequest(WebViewHostClipboard.PLUGIN_ID, WebViewHostClipboard.CMD_READ_TEXT, BinaryValue.Null)
            ?: return localClipboardMirror
        val text = reply["text"]?.takeIf { !it.isNull }?.asString()
        if (text != null) {
            localClipboardMirror = text
        }
        return text
    }

    private fun findDraggableAncestor(hitElement: WebDomElement?): WebDomElement? {
        var cur: WebDomElement? = hitElement
        while (cur != null) {
            val explicit = cur.getAttribute("draggable")?.trim()?.lowercase()
            when (explicit) {
                "true" -> return cur
                "false" -> {}
                else -> {
                    if (cur.lowerTagName == "img" || (cur.lowerTagName == "a" && cur.hasAttribute("href"))) {
                        return cur
                    }
                }
            }
            cur = cur.parentElement
        }
        return null
    }

    private fun defineAccessor(
        target: GenericObject,
        name: String,
        getter: BaseFunction,
        setter: BaseFunction = jsGlobal.NOOP
    ) {
        val prop = BaseObject.ExtendedProperty(getter, setter, enumerable = true).apply {
            configurable = true
        }
        target.setProperty(name, prop)
    }

    private fun createDomException(name: String, message: String): BaseObject {
        val ctor = jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction
        return ctor?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name)) ?: jsGlobal.wrap("$name: $message")
    }

    private fun throwDomException(name: String, message: String): Nothing {
        throw JSError.Thrown(createDomException(name, message))
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
