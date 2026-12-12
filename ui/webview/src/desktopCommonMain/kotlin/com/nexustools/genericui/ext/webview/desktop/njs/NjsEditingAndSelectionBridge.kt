package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomComment
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocumentFragment
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocumentType
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomMutationRecord
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomNode
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomText
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

/**
 * Installs W3C `Range`, `Selection`, `window.getSelection()`, `document.getSelection()`,
 * `document.createRange()`, `document.execCommand()` / `queryCommand*()`, and full
 * `contentEditable` / `designMode` keyboard editing with `beforeinput`/`input`/`selectionchange`
 * events and undo/redo history onto an NJS worker runtime.
 */
class NjsEditingAndSelectionBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine,
    private val registry: NjsDomNodeRegistry,
    private val events: NjsDomEventSystem,
    private val scheduler: NjsEventScheduler,
    private val windowObj: GenericObject
) {
    companion object {
        private const val START_TO_START = 0
        private const val START_TO_END = 1
        private const val END_TO_END = 2
        private const val END_TO_START = 3
        private const val MAX_UNDO_ENTRIES = 64

        private val BLOCK_TAGS = setOf(
            "p", "div", "h1", "h2", "h3", "h4", "h5", "h6",
            "li", "blockquote", "pre", "section", "article",
            "header", "footer", "aside", "main", "nav"
        )

        private val INLINE_FORMAT_TAGS = setOf(
            "b", "strong", "i", "em", "u", "s", "strike", "del",
            "font", "big", "small", "sub", "sup", "tt", "mark"
        )

        private val FORMAT_CSS_PROPS = setOf(
            "color", "background-color", "font-weight", "font-style",
            "text-decoration", "font-family", "font-size"
        )

        private val SUPPORTED_COMMANDS = setOf(
            "bold", "italic", "underline", "strikethrough",
            "inserttext", "inserthtml", "insertlinebreak",
            "delete", "forwarddelete", "selectall",
            "undo", "redo", "copy", "cut", "paste",
            "forecolor", "backcolor", "hilitecolor", "fontname", "fontsize",
            "justifyleft", "justifycenter", "justifyright", "justifyfull",
            "insertunorderedlist", "insertorderedlist",
            "createlink", "unlink", "removeformat", "formatblock"
        )
    }

    private class RangeModel(
        var startContainer: WebDomNode,
        var startOffset: Int,
        var endContainer: WebDomNode,
        var endOffset: Int
    ) {
        val collapsed: Boolean
            get() = startContainer === endContainer && startOffset == endOffset
    }

    private data class UndoSnapshot(
        val host: WebDomElement,
        val html: String,
        val anchorLinearOffset: Int,
        val focusLinearOffset: Int
    )

    private val jsToRange = LinkedHashMap<BaseObject, RangeModel>()
    private val rangeToJs = LinkedHashMap<RangeModel, GenericObject>()
    private val selectedRanges = ArrayList<RangeModel>()
    private var directionForward: Boolean = true
    private var isDispatchingSelectionChange: Boolean = false

    private val undoStack = ArrayList<UndoSnapshot>()
    private val redoStack = ArrayList<UndoSnapshot>()

    private lateinit var rangeCtor: AbstractFunction
    private lateinit var selectionCtor: AbstractFunction
    private lateinit var selectionObj: GenericObject

    var onClipboardCommand: ((kind: String) -> Boolean)? = null

    fun install() {
        installRangeConstructor()
        installSelectionConstructor()
        installWindowAndDocumentBindings()
    }

    fun resetForNewDocument() {
        jsToRange.clear()
        rangeToJs.clear()
        selectedRanges.clear()
        directionForward = true
        undoStack.clear()
        redoStack.clear()
    }

    fun isElementEditable(el: WebDomElement?): Boolean {
        if (el == null) return false
        val doc = el.ownerDocument ?: engine.document
        if (doc.designMode.equals("on", ignoreCase = true) || engine.cssResolver.isDocumentInDesignMode(doc)) {
            return true
        }
        var cur: WebDomElement? = el
        while (cur != null) {
            when (cur.getAttribute("contenteditable")?.trim()?.lowercase()) {
                "", "true", "plaintext-only" -> return true
                "false" -> return false
            }
            cur = cur.parentElement
        }
        return false
    }

    fun readSelectedText(): String {
        val active = engine.document.activeElement
        if (active != null && (active.lowerTagName == "input" || active.lowerTagName == "textarea")) {
            val v = active.value
            val start = active.selectionStartPos.coerceIn(0, v.length)
            val end = active.selectionEndPos.coerceIn(start, v.length)
            return v.substring(start, end)
        }
        return computeSelectionString()
    }

    fun deleteSelectedRange(): Boolean {
        val active = engine.document.activeElement
        if (active != null && (active.lowerTagName == "input" || active.lowerTagName == "textarea")) {
            if (active.hasAttribute("disabled") || active.hasAttribute("readonly")) return false
            val v = active.value
            val start = active.selectionStartPos.coerceIn(0, v.length)
            val end = active.selectionEndPos.coerceIn(start, v.length)
            if (start == end) return false
            active.value = v.substring(0, start) + v.substring(end)
            active.selectionStartPos = start
            active.selectionEndPos = start
            dispatchInputEvent(active, "deleteByCut", null)
            return true
        }
        val range = selectedRanges.firstOrNull() ?: return false
        if (range.collapsed) return false
        val host = findEditingHost(range.startContainer) ?: return false
        pushUndoSnapshot(host)
        deleteRangeContents(range)
        notifySelectionChanged()
        dispatchInputEvent(host, "deleteByCut", null)
        return true
    }

    fun insertTextAtSelection(text: String): Boolean {
        val active = engine.document.activeElement
        if (active != null && (active.lowerTagName == "input" || active.lowerTagName == "textarea")) {
            if (active.hasAttribute("disabled") || active.hasAttribute("readonly")) return false
            val v = active.value
            val start = active.selectionStartPos.coerceIn(0, v.length)
            val end = active.selectionEndPos.coerceIn(start, v.length)
            active.value = v.substring(0, start) + text + v.substring(end)
            val caret = start + text.length
            active.selectionStartPos = caret
            active.selectionEndPos = caret
            dispatchInputEvent(active, "insertFromPaste", text)
            return true
        }
        val targetRange = ensureEditableRange(active) ?: return false
        val host = findEditingHost(targetRange.startContainer) ?: return false
        pushUndoSnapshot(host)
        insertPlainTextIntoRange(targetRange, text)
        notifySelectionChanged()
        dispatchInputEvent(host, "insertFromPaste", text)
        return true
    }

    fun handleKeyInput(
        focusedElement: WebDomElement?,
        key: String,
        text: String,
        ctrl: Boolean,
        shift: Boolean,
        alt: Boolean,
        meta: Boolean
    ): Boolean {
        val targetEl = focusedElement ?: engine.document.activeElement ?: engine.document.body ?: return false
        if (!isElementEditable(targetEl)) return false

        val host = findEditingHost(targetEl) ?: targetEl
        val hasMod = (ctrl || meta) && !alt

        if (hasMod) {
            return when (key.lowercase()) {
                "a" -> {
                    selectAllInHost(host)
                    true
                }
                "z" -> {
                    if (shift) performRedo() else performUndo()
                }
                "y" -> performRedo()
                else -> false
            }
        }
        if (ctrl || alt || meta) return false

        when (key) {
            "ArrowLeft", "ArrowRight", "ArrowUp", "ArrowDown", "Home", "End" -> {
                handleCaretNavigation(host, key, shift)
                return true
            }
            "Backspace" -> {
                val range = ensureEditableRange(targetEl) ?: return false
                if (!dispatchBeforeInputEvent(host, "deleteContentBackward", null)) return true
                pushUndoSnapshot(host)
                performDeleteBackward(range, host)
                notifySelectionChanged()
                dispatchInputEvent(host, "deleteContentBackward", null)
                return true
            }
            "Delete" -> {
                val range = ensureEditableRange(targetEl) ?: return false
                if (!dispatchBeforeInputEvent(host, "deleteContentForward", null)) return true
                pushUndoSnapshot(host)
                performDeleteForward(range, host)
                notifySelectionChanged()
                dispatchInputEvent(host, "deleteContentForward", null)
                return true
            }
            "Enter" -> {
                val range = ensureEditableRange(targetEl) ?: return false
                val plaintextOnly = isPlainTextOnlyHost(host)
                val inputType = if (plaintextOnly) "insertLineBreak" else "insertParagraph"
                if (!dispatchBeforeInputEvent(host, inputType, null)) return true
                pushUndoSnapshot(host)
                if (plaintextOnly) {
                    insertPlainTextIntoRange(range, "\n")
                } else {
                    insertLineBreakIntoRange(range)
                }
                notifySelectionChanged()
                dispatchInputEvent(host, inputType, null)
                return true
            }
            else -> {
                val inserted = if (text.isNotEmpty()) text else if (key.length == 1) key else ""
                if (inserted.isEmpty()) return false
                val range = ensureEditableRange(targetEl) ?: return false
                if (!dispatchBeforeInputEvent(host, "insertText", inserted)) return true
                pushUndoSnapshot(host)
                insertPlainTextIntoRange(range, inserted)
                notifySelectionChanged()
                dispatchInputEvent(host, "insertText", inserted)
                return true
            }
        }
    }

    // -------------------------------------------------------------------------
    // Constructors & Document/Window installation
    // -------------------------------------------------------------------------

    private fun installRangeConstructor() {
        rangeCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val model = RangeModel(engine.document, 0, engine.document, 0)
                return wrapRangeModel(model)
            }
            override fun name(): String = "Range"
        }

        val proto = rangeCtor.prototype() as GenericObject
        for (c in listOf(rangeCtor, proto)) {
            c.setHidden("START_TO_START", jsGlobal.wrap(START_TO_START.toDouble()))
            c.setHidden("START_TO_END", jsGlobal.wrap(START_TO_END.toDouble()))
            c.setHidden("END_TO_END", jsGlobal.wrap(END_TO_END.toDouble()))
            c.setHidden("END_TO_START", jsGlobal.wrap(END_TO_START.toDouble()))
        }

        defineAccessor(proto, "startContainer", fn("get_startContainer") { _this, _ ->
            registry.wrapNode(requireRange(_this, "startContainer").startContainer)
        })
        defineAccessor(proto, "startOffset", fn("get_startOffset") { _this, _ ->
            jsGlobal.wrap(requireRange(_this, "startOffset").startOffset.toDouble())
        })
        defineAccessor(proto, "endContainer", fn("get_endContainer") { _this, _ ->
            registry.wrapNode(requireRange(_this, "endContainer").endContainer)
        })
        defineAccessor(proto, "endOffset", fn("get_endOffset") { _this, _ ->
            jsGlobal.wrap(requireRange(_this, "endOffset").endOffset.toDouble())
        })
        defineAccessor(proto, "collapsed", fn("get_collapsed") { _this, _ ->
            jsGlobal.wrap(requireRange(_this, "collapsed").collapsed)
        })
        defineAccessor(proto, "commonAncestorContainer", fn("get_commonAncestorContainer") { _this, _ ->
            val r = requireRange(_this, "commonAncestorContainer")
            registry.wrapNode(computeCommonAncestor(r.startContainer, r.endContainer))
        })

        proto.setHidden("setStart", fn("setStart") { _this, p ->
            val r = requireRange(_this, "setStart")
            val node = requireDomNode(p.getOrNull(0), "setStart")
            val off = p.getOrNull(1)?.toInt() ?: 0
            setRangeStart(r, node, off)
            Undefined
        })
        proto.setHidden("setEnd", fn("setEnd") { _this, p ->
            val r = requireRange(_this, "setEnd")
            val node = requireDomNode(p.getOrNull(0), "setEnd")
            val off = p.getOrNull(1)?.toInt() ?: 0
            setRangeEnd(r, node, off)
            Undefined
        })
        proto.setHidden("setStartBefore", fn("setStartBefore") { _this, p ->
            val r = requireRange(_this, "setStartBefore")
            val node = requireDomNode(p.getOrNull(0), "setStartBefore")
            val parent = node.parentNode ?: throwDomException("InvalidNodeTypeError", "Node has no parent")
            setRangeStart(r, parent, parent.childNodes.indexOf(node))
            Undefined
        })
        proto.setHidden("setStartAfter", fn("setStartAfter") { _this, p ->
            val r = requireRange(_this, "setStartAfter")
            val node = requireDomNode(p.getOrNull(0), "setStartAfter")
            val parent = node.parentNode ?: throwDomException("InvalidNodeTypeError", "Node has no parent")
            setRangeStart(r, parent, parent.childNodes.indexOf(node) + 1)
            Undefined
        })
        proto.setHidden("setEndBefore", fn("setEndBefore") { _this, p ->
            val r = requireRange(_this, "setEndBefore")
            val node = requireDomNode(p.getOrNull(0), "setEndBefore")
            val parent = node.parentNode ?: throwDomException("InvalidNodeTypeError", "Node has no parent")
            setRangeEnd(r, parent, parent.childNodes.indexOf(node))
            Undefined
        })
        proto.setHidden("setEndAfter", fn("setEndAfter") { _this, p ->
            val r = requireRange(_this, "setEndAfter")
            val node = requireDomNode(p.getOrNull(0), "setEndAfter")
            val parent = node.parentNode ?: throwDomException("InvalidNodeTypeError", "Node has no parent")
            setRangeEnd(r, parent, parent.childNodes.indexOf(node) + 1)
            Undefined
        })
        proto.setHidden("collapse", fn("collapse") { _this, p ->
            val r = requireRange(_this, "collapse")
            val toStart = p.getOrNull(0)?.takeIf { it !== Undefined }?.toBool() ?: false
            if (toStart) {
                r.endContainer = r.startContainer
                r.endOffset = r.startOffset
            } else {
                r.startContainer = r.endContainer
                r.startOffset = r.endOffset
            }
            Undefined
        })
        proto.setHidden("selectNode", fn("selectNode") { _this, p ->
            val r = requireRange(_this, "selectNode")
            val node = requireDomNode(p.getOrNull(0), "selectNode")
            val parent = node.parentNode ?: throwDomException("InvalidNodeTypeError", "Node has no parent")
            val idx = parent.childNodes.indexOf(node)
            r.startContainer = parent
            r.startOffset = idx
            r.endContainer = parent
            r.endOffset = idx + 1
            Undefined
        })
        proto.setHidden("selectNodeContents", fn("selectNodeContents") { _this, p ->
            val r = requireRange(_this, "selectNodeContents")
            val node = requireDomNode(p.getOrNull(0), "selectNodeContents")
            if (node is WebDomDocumentType) {
                throwDomException("InvalidNodeTypeError", "Cannot select contents of a DocumentType node")
            }
            r.startContainer = node
            r.startOffset = 0
            r.endContainer = node
            r.endOffset = nodeMaxOffset(node)
            Undefined
        })
        proto.setHidden("compareBoundaryPoints", fn("compareBoundaryPoints") { _this, p ->
            val r = requireRange(_this, "compareBoundaryPoints")
            val how = p.getOrNull(0)?.toInt() ?: 0
            val src = requireRange(p.getOrNull(1), "compareBoundaryPoints.sourceRange")
            val cmp = when (how) {
                START_TO_START -> compareBoundaryPoints(r.startContainer, r.startOffset, src.startContainer, src.startOffset)
                START_TO_END -> compareBoundaryPoints(r.endContainer, r.endOffset, src.startContainer, src.startOffset)
                END_TO_END -> compareBoundaryPoints(r.endContainer, r.endOffset, src.endContainer, src.endOffset)
                END_TO_START -> compareBoundaryPoints(r.startContainer, r.startOffset, src.endContainer, src.endOffset)
                else -> throwDomException("NotSupportedError", "Invalid boundary comparison type $how")
            }
            jsGlobal.wrap(cmp.toDouble())
        })
        proto.setHidden("deleteContents", fn("deleteContents") { _this, _ ->
            deleteRangeContents(requireRange(_this, "deleteContents"))
            Undefined
        })
        proto.setHidden("extractContents", fn("extractContents") { _this, _ ->
            val frag = extractRangeContents(requireRange(_this, "extractContents"))
            registry.wrapNode(frag)
        })
        proto.setHidden("cloneContents", fn("cloneContents") { _this, _ ->
            val frag = cloneRangeContents(requireRange(_this, "cloneContents"))
            registry.wrapNode(frag)
        })
        proto.setHidden("insertNode", fn("insertNode") { _this, p ->
            val r = requireRange(_this, "insertNode")
            val node = requireDomNode(p.getOrNull(0), "insertNode")
            insertNodeIntoRange(r, node)
            Undefined
        })
        proto.setHidden("surroundContents", fn("surroundContents") { _this, p ->
            val r = requireRange(_this, "surroundContents")
            val newParent = requireDomNode(p.getOrNull(0), "surroundContents")
            surroundRangeContents(r, newParent)
            Undefined
        })
        proto.setHidden("cloneRange", fn("cloneRange") { _this, _ ->
            val r = requireRange(_this, "cloneRange")
            wrapRangeModel(RangeModel(r.startContainer, r.startOffset, r.endContainer, r.endOffset))
        })
        proto.setHidden("detach", fn("detach") { _, _ -> Undefined })
        proto.setHidden("toString", fn("toString") { _this, _ ->
            jsGlobal.wrap(rangeToString(requireRange(_this, "toString")))
        })
        proto.setHidden("getClientRects", fn("getClientRects") { _this, _ ->
            val rects = computeRangeClientRects(requireRange(_this, "getClientRects"))
            GenericArray(jsGlobal, jsGlobal.Array, rects.map { rectToJs(it) as BaseObject? }.toTypedArray())
        })
        proto.setHidden("getBoundingClientRect", fn("getBoundingClientRect") { _this, _ ->
            val rects = computeRangeClientRects(requireRange(_this, "getBoundingClientRect"))
            val merged = mergeRects(rects)
            rectToJs(merged)
        })
        proto.setHidden("isPointInRange", fn("isPointInRange") { _this, p ->
            val r = requireRange(_this, "isPointInRange")
            val node = requireDomNode(p.getOrNull(0), "isPointInRange")
            val off = (p.getOrNull(1)?.toInt() ?: 0).coerceIn(0, nodeMaxOffset(node))
            val afterStart = compareBoundaryPoints(node, off, r.startContainer, r.startOffset) >= 0
            val beforeEnd = compareBoundaryPoints(node, off, r.endContainer, r.endOffset) <= 0
            jsGlobal.wrap(afterStart && beforeEnd)
        })
        proto.setHidden("comparePoint", fn("comparePoint") { _this, p ->
            val r = requireRange(_this, "comparePoint")
            val node = requireDomNode(p.getOrNull(0), "comparePoint")
            val off = (p.getOrNull(1)?.toInt() ?: 0).coerceIn(0, nodeMaxOffset(node))
            val res = when {
                compareBoundaryPoints(node, off, r.startContainer, r.startOffset) < 0 -> -1
                compareBoundaryPoints(node, off, r.endContainer, r.endOffset) > 0 -> 1
                else -> 0
            }
            jsGlobal.wrap(res.toDouble())
        })
        proto.setHidden("intersectsNode", fn("intersectsNode") { _this, p ->
            val r = requireRange(_this, "intersectsNode")
            val node = requireDomNode(p.getOrNull(0), "intersectsNode")
            val parent = node.parentNode
            if (parent == null) {
                jsGlobal.wrap(false)
            } else {
                val idx = parent.childNodes.indexOf(node)
                val beforeEnd = compareBoundaryPoints(parent, idx, r.endContainer, r.endOffset) < 0
                val afterStart = compareBoundaryPoints(parent, idx + 1, r.startContainer, r.startOffset) > 0
                jsGlobal.wrap(beforeEnd && afterStart)
            }
        })
        proto.setHidden("createContextualFragment", fn("createContextualFragment") { _this, p ->
            val r = requireRange(_this, "createContextualFragment")
            val html = p.getOrNull(0)?.toString().orEmpty()
            val doc = r.startContainer.ownerDocument ?: engine.document
            val ctx = (r.startContainer as? WebDomElement) ?: r.startContainer.parentElement
            val frag = doc.createDocumentFragment()
            val nodes = WebDomHtmlParser.parseFragment(html, ctx, doc)
            for (n in nodes) frag.appendChild(n)
            registry.wrapNode(frag)
        })

        windowObj.setHidden("Range", rangeCtor)
        jsGlobal.setHidden("Range", rangeCtor)
    }

    private fun installSelectionConstructor() {
        selectionCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
            override fun construct(vararg params: BaseObject): BaseObject {
                throw JSError.JavaException("TypeError", "Illegal constructor")
            }
            override fun name(): String = "Selection"
        }

        val proto = selectionCtor.prototype() as GenericObject
        defineAccessor(proto, "anchorNode", fn("get_anchorNode") { _, _ ->
            val first = selectedRanges.firstOrNull() ?: return@fn Null
            val node = if (directionForward) first.startContainer else first.endContainer
            registry.wrapNode(node)
        })
        defineAccessor(proto, "anchorOffset", fn("get_anchorOffset") { _, _ ->
            val first = selectedRanges.firstOrNull() ?: return@fn jsGlobal.wrap(0.0)
            val off = if (directionForward) first.startOffset else first.endOffset
            jsGlobal.wrap(off.toDouble())
        })
        defineAccessor(proto, "focusNode", fn("get_focusNode") { _, _ ->
            val last = selectedRanges.lastOrNull() ?: return@fn Null
            val node = if (directionForward) last.endContainer else last.startContainer
            registry.wrapNode(node)
        })
        defineAccessor(proto, "focusOffset", fn("get_focusOffset") { _, _ ->
            val last = selectedRanges.lastOrNull() ?: return@fn jsGlobal.wrap(0.0)
            val off = if (directionForward) last.endOffset else last.startOffset
            jsGlobal.wrap(off.toDouble())
        })
        defineAccessor(proto, "isCollapsed", fn("get_isCollapsed") { _, _ ->
            val collapsed = selectedRanges.isEmpty() || selectedRanges.all { it.collapsed }
            jsGlobal.wrap(collapsed)
        })
        defineAccessor(proto, "rangeCount", fn("get_rangeCount") { _, _ ->
            jsGlobal.wrap(selectedRanges.size.toDouble())
        })
        defineAccessor(proto, "type", fn("get_type") { _, _ ->
            val t = when {
                selectedRanges.isEmpty() -> "None"
                selectedRanges.all { it.collapsed } -> "Caret"
                else -> "Range"
            }
            jsGlobal.wrap(t)
        })

        proto.setHidden("getRangeAt", fn("getRangeAt") { _, p ->
            val idx = p.getOrNull(0)?.toInt() ?: -1
            if (idx !in selectedRanges.indices) {
                throwDomException("IndexSizeError", "Selection.getRangeAt: index $idx out of bounds")
            }
            wrapRangeModel(selectedRanges[idx])
        })
        proto.setHidden("addRange", fn("addRange") { _, p ->
            val r = requireRange(p.getOrNull(0), "addRange")
            if (selectedRanges.none { it === r }) {
                selectedRanges.add(r)
                directionForward = true
                notifySelectionChanged()
            }
            Undefined
        })
        proto.setHidden("removeRange", fn("removeRange") { _, p ->
            val r = requireRange(p.getOrNull(0), "removeRange")
            if (!selectedRanges.remove(r)) {
                throwDomException("NotFoundError", "The range is not in this Selection")
            }
            notifySelectionChanged()
            Undefined
        })
        val removeAllFn = fn("removeAllRanges") { _, _ ->
            if (selectedRanges.isNotEmpty()) {
                selectedRanges.clear()
                directionForward = true
                notifySelectionChanged()
            }
            Undefined
        }
        proto.setHidden("removeAllRanges", removeAllFn)
        proto.setHidden("empty", removeAllFn)

        val collapseFn = fn("collapse") { _, p ->
            val arg0 = p.getOrNull(0)
            if (arg0 == null || arg0 === Null || arg0 === Undefined) {
                selectedRanges.clear()
                directionForward = true
                notifySelectionChanged()
                return@fn Undefined
            }
            val node = requireDomNode(arg0, "collapse")
            val off = validateOffset(node, p.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0)
            setSingleRange(RangeModel(node, off, node, off), forward = true)
            Undefined
        }
        proto.setHidden("collapse", collapseFn)
        proto.setHidden("setPosition", collapseFn)

        proto.setHidden("collapseToStart", fn("collapseToStart") { _, _ ->
            val first = selectedRanges.firstOrNull()
                ?: throwDomException("InvalidStateError", "Selection has no ranges to collapse")
            setSingleRange(RangeModel(first.startContainer, first.startOffset, first.startContainer, first.startOffset), forward = true)
            Undefined
        })
        proto.setHidden("collapseToEnd", fn("collapseToEnd") { _, _ ->
            val last = selectedRanges.lastOrNull()
                ?: throwDomException("InvalidStateError", "Selection has no ranges to collapse")
            setSingleRange(RangeModel(last.endContainer, last.endOffset, last.endContainer, last.endOffset), forward = true)
            Undefined
        })
        proto.setHidden("extend", fn("extend") { _, p ->
            val cur = selectedRanges.firstOrNull()
                ?: throwDomException("InvalidStateError", "Selection.extend requires an existing range")
            val focusNode = requireDomNode(p.getOrNull(0), "extend")
            val focusOff = validateOffset(focusNode, p.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0)
            val anchorNode = if (directionForward) cur.startContainer else cur.endContainer
            val anchorOff = if (directionForward) cur.startOffset else cur.endOffset
            val cmp = compareBoundaryPoints(anchorNode, anchorOff, focusNode, focusOff)
            if (cmp <= 0) {
                setSingleRange(RangeModel(anchorNode, anchorOff, focusNode, focusOff), forward = true)
            } else {
                setSingleRange(RangeModel(focusNode, focusOff, anchorNode, anchorOff), forward = false)
            }
            Undefined
        })
        proto.setHidden("setBaseAndExtent", fn("setBaseAndExtent") { _, p ->
            val anchorNode = requireDomNode(p.getOrNull(0), "setBaseAndExtent.anchorNode")
            val anchorOff = validateOffset(anchorNode, p.getOrNull(1)?.toInt() ?: 0)
            val focusNode = requireDomNode(p.getOrNull(2), "setBaseAndExtent.focusNode")
            val focusOff = validateOffset(focusNode, p.getOrNull(3)?.toInt() ?: 0)
            val cmp = compareBoundaryPoints(anchorNode, anchorOff, focusNode, focusOff)
            if (cmp <= 0) {
                setSingleRange(RangeModel(anchorNode, anchorOff, focusNode, focusOff), forward = true)
            } else {
                setSingleRange(RangeModel(focusNode, focusOff, anchorNode, anchorOff), forward = false)
            }
            Undefined
        })
        proto.setHidden("selectAllChildren", fn("selectAllChildren") { _, p ->
            val parent = requireDomNode(p.getOrNull(0), "selectAllChildren")
            if (parent is WebDomDocumentType) {
                throwDomException("InvalidNodeTypeError", "Cannot select children of DocumentType")
            }
            setSingleRange(RangeModel(parent, 0, parent, nodeMaxOffset(parent)), forward = true)
            Undefined
        })
        proto.setHidden("deleteFromDocument", fn("deleteFromDocument") { _, _ ->
            if (selectedRanges.isNotEmpty()) {
                for (r in selectedRanges.toList()) {
                    deleteRangeContents(r)
                }
                notifySelectionChanged()
            }
            Undefined
        })
        proto.setHidden("containsNode", fn("containsNode") { _, p ->
            val node = registry.unwrapNode(p.getOrNull(0)) ?: return@fn jsGlobal.wrap(false)
            val partial = p.getOrNull(1)?.takeIf { it !== Undefined }?.toBool() ?: false
            val parent = node.parentNode ?: return@fn jsGlobal.wrap(false)
            val idx = parent.childNodes.indexOf(node)
            val hit = selectedRanges.any { r ->
                val startCmp = compareBoundaryPoints(parent, idx, r.startContainer, r.startOffset)
                val endCmp = compareBoundaryPoints(parent, idx + 1, r.endContainer, r.endOffset)
                if (!partial) {
                    startCmp >= 0 && endCmp <= 0
                } else {
                    val nodeStartBeforeRangeEnd = compareBoundaryPoints(parent, idx, r.endContainer, r.endOffset) < 0
                    val nodeEndAfterRangeStart = compareBoundaryPoints(parent, idx + 1, r.startContainer, r.startOffset) > 0
                    nodeStartBeforeRangeEnd && nodeEndAfterRangeStart
                }
            }
            jsGlobal.wrap(hit)
        })
        proto.setHidden("toString", fn("toString") { _, _ ->
            jsGlobal.wrap(computeSelectionString())
        })

        selectionObj = GenericObject(selectionCtor, jsGlobal)
        windowObj.setHidden("Selection", selectionCtor)
        jsGlobal.setHidden("Selection", selectionCtor)
    }

    private fun installWindowAndDocumentBindings() {
        val getSelFn = fn("getSelection") { _, _ -> selectionObj }
        windowObj.setHidden("getSelection", getSelFn)
        jsGlobal.setHidden("getSelection", getSelFn)

        val docCtor = jsGlobal.get("Document", Scopable.OR_NULL) as? BaseFunction
        val docProto = docCtor?.prototype() as? GenericObject ?: return

        docProto.setHidden("getSelection", getSelFn)
        docProto.setHidden("createRange", fn("createRange") { _this, _ ->
            val doc = (registry.unwrapNode(_this) as? WebDomDocument) ?: engine.document
            wrapRangeModel(RangeModel(doc, 0, doc, 0))
        })
        docProto.setHidden("execCommand", fn("execCommand") { _, p ->
            val commandId = p.getOrNull(0)?.toString().orEmpty()
            val value = p.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }?.toString()
            jsGlobal.wrap(executeCommand(commandId, value))
        })
        docProto.setHidden("queryCommandSupported", fn("queryCommandSupported") { _, p ->
            val cmd = p.getOrNull(0)?.toString()?.trim()?.lowercase().orEmpty()
            jsGlobal.wrap(cmd in SUPPORTED_COMMANDS)
        })
        docProto.setHidden("queryCommandEnabled", fn("queryCommandEnabled") { _, p ->
            val cmd = p.getOrNull(0)?.toString()?.trim()?.lowercase().orEmpty()
            jsGlobal.wrap(isCommandEnabled(cmd))
        })
        docProto.setHidden("queryCommandState", fn("queryCommandState") { _, p ->
            val cmd = p.getOrNull(0)?.toString()?.trim()?.lowercase().orEmpty()
            jsGlobal.wrap(queryCommandStateValue(cmd))
        })
        docProto.setHidden("queryCommandValue", fn("queryCommandValue") { _, p ->
            val cmd = p.getOrNull(0)?.toString()?.trim()?.lowercase().orEmpty()
            jsGlobal.wrap(queryCommandStringValue(cmd))
        })
        docProto.setHidden("queryCommandIndeterm", fn("queryCommandIndeterm") { _, _ ->
            jsGlobal.wrap(false)
        })
    }

    // -------------------------------------------------------------------------
    // execCommand & queryCommand*
    // -------------------------------------------------------------------------

    private fun isCommandEnabled(cmd: String): Boolean {
        if (cmd !in SUPPORTED_COMMANDS) return false
        return when (cmd) {
            "selectall", "copy" -> true
            "undo" -> undoStack.isNotEmpty()
            "redo" -> redoStack.isNotEmpty()
            "cut", "paste" -> resolveActiveEditableHost() != null
            else -> resolveActiveEditableHost() != null
        }
    }

    private fun executeCommand(rawCommand: String, value: String?): Boolean {
        val cmd = rawCommand.trim().lowercase()
        if (cmd !in SUPPORTED_COMMANDS) return false

        when (cmd) {
            "selectall" -> {
                val host = resolveActiveEditableHost() ?: engine.document.body ?: engine.document.documentElement ?: return false
                selectAllInHost(host)
                return true
            }
            "undo" -> return performUndo()
            "redo" -> return performRedo()
            "copy", "cut", "paste" -> return onClipboardCommand?.invoke(cmd) ?: false
        }

        val host = resolveActiveEditableHost() ?: return false
        val range = ensureEditableRange(host) ?: return false

        return when (cmd) {
            "inserttext" -> {
                val txt = value.orEmpty()
                pushUndoSnapshot(host)
                insertPlainTextIntoRange(range, txt)
                notifySelectionChanged()
                dispatchInputEvent(host, "insertText", txt)
                true
            }
            "inserthtml" -> {
                val html = value.orEmpty()
                pushUndoSnapshot(host)
                insertHtmlIntoRange(range, html, host)
                notifySelectionChanged()
                dispatchInputEvent(host, "insertFromPaste", null)
                true
            }
            "insertlinebreak" -> {
                pushUndoSnapshot(host)
                insertLineBreakIntoRange(range)
                notifySelectionChanged()
                dispatchInputEvent(host, "insertLineBreak", null)
                true
            }
            "delete" -> {
                pushUndoSnapshot(host)
                performDeleteBackward(range, host)
                notifySelectionChanged()
                dispatchInputEvent(host, "deleteContentBackward", null)
                true
            }
            "forwarddelete" -> {
                pushUndoSnapshot(host)
                performDeleteForward(range, host)
                notifySelectionChanged()
                dispatchInputEvent(host, "deleteContentForward", null)
                true
            }
            "bold", "italic", "underline", "strikethrough" -> {
                pushUndoSnapshot(host)
                val ok = toggleInlineCommand(range, cmd)
                notifySelectionChanged()
                dispatchInputEvent(host, "format${cmd.replaceFirstChar { it.uppercaseChar() }}", null)
                ok
            }
            "forecolor", "backcolor", "hilitecolor", "fontname", "fontsize" -> {
                val v = value?.trim().orEmpty()
                if (v.isEmpty()) return false
                pushUndoSnapshot(host)
                val ok = applyInlineStyleCommand(range, cmd, v)
                notifySelectionChanged()
                dispatchInputEvent(host, "formatStyle", v)
                ok
            }
            "createlink" -> {
                val href = value?.trim().orEmpty()
                if (href.isEmpty()) return false
                pushUndoSnapshot(host)
                val ok = applyCreateLink(range, href)
                notifySelectionChanged()
                dispatchInputEvent(host, "formatCreateLink", href)
                ok
            }
            "unlink" -> {
                pushUndoSnapshot(host)
                val ok = removeAncestorTagFromRange(range, setOf("a"))
                notifySelectionChanged()
                dispatchInputEvent(host, "formatUnlink", null)
                ok
            }
            "removeformat" -> {
                pushUndoSnapshot(host)
                val ok = removeFormattingFromRange(range, host)
                notifySelectionChanged()
                dispatchInputEvent(host, "formatRemove", null)
                ok
            }
            "justifyleft", "justifycenter", "justifyright", "justifyfull" -> {
                val align = when (cmd) {
                    "justifyleft" -> "left"
                    "justifycenter" -> "center"
                    "justifyright" -> "right"
                    else -> "justify"
                }
                pushUndoSnapshot(host)
                val ok = applyBlockAlignment(range, host, align)
                notifySelectionChanged()
                dispatchInputEvent(host, "formatJustify", align)
                ok
            }
            "formatblock" -> {
                val tag = value.orEmpty().trim().removePrefix("<").removeSuffix(">").lowercase()
                if (tag.isEmpty()) return false
                pushUndoSnapshot(host)
                val ok = applyFormatBlock(range, host, tag)
                notifySelectionChanged()
                dispatchInputEvent(host, "formatBlock", tag)
                ok
            }
            "insertunorderedlist", "insertorderedlist" -> {
                val listTag = if (cmd == "insertunorderedlist") "ul" else "ol"
                pushUndoSnapshot(host)
                val ok = toggleListAroundRange(range, host, listTag)
                notifySelectionChanged()
                dispatchInputEvent(host, if (listTag == "ul") "insertUnorderedList" else "insertOrderedList", null)
                ok
            }
            else -> false
        }
    }

    private fun queryCommandStateValue(cmd: String): Boolean {
        val range = selectedRanges.firstOrNull() ?: return false
        val probeNode = range.startContainer
        return when (cmd) {
            "bold" -> hasInlineState(probeNode, setOf("b", "strong"), "font-weight") { v ->
                v.equals("bold", ignoreCase = true) || (v.toIntOrNull() ?: 0) >= 600
            }
            "italic" -> hasInlineState(probeNode, setOf("i", "em"), "font-style") { v ->
                v.equals("italic", ignoreCase = true) || v.equals("oblique", ignoreCase = true)
            }
            "underline" -> hasInlineState(probeNode, setOf("u"), "text-decoration") { v ->
                v.contains("underline", ignoreCase = true)
            }
            "strikethrough" -> hasInlineState(probeNode, setOf("s", "strike", "del"), "text-decoration") { v ->
                v.contains("line-through", ignoreCase = true)
            }
            "justifyleft" -> resolveEnclosingTextAlign(probeNode) == "left"
            "justifycenter" -> resolveEnclosingTextAlign(probeNode) == "center"
            "justifyright" -> resolveEnclosingTextAlign(probeNode) == "right"
            "justifyfull" -> resolveEnclosingTextAlign(probeNode) == "justify"
            "insertunorderedlist" -> findAncestorByTags(probeNode, setOf("ul")) != null
            "insertorderedlist" -> findAncestorByTags(probeNode, setOf("ol")) != null
            else -> false
        }
    }

    private fun queryCommandStringValue(cmd: String): String {
        val range = selectedRanges.firstOrNull() ?: return ""
        val probe = range.startContainer
        return when (cmd) {
            "forecolor" -> findNearestInlineStyle(probe, "color").orEmpty()
            "backcolor", "hilitecolor" -> findNearestInlineStyle(probe, "background-color").orEmpty()
            "fontname" -> findNearestInlineStyle(probe, "font-family")
                ?: findAncestorByTags(probe, setOf("font"))?.getAttribute("face").orEmpty()
            "fontsize" -> findAncestorByTags(probe, setOf("font"))?.getAttribute("size")
                ?: findNearestInlineStyle(probe, "font-size").orEmpty()
            "formatblock" -> {
                val host = findEditingHost(probe)
                val blk = findEnclosingBlock(probe, host)
                if (blk != null && blk !== host) blk.lowerTagName else ""
            }
            "createlink" -> findAncestorByTags(probe, setOf("a"))?.getAttribute("href").orEmpty()
            else -> ""
        }
    }

    // -------------------------------------------------------------------------
    // Editing & Formatting Helpers
    // -------------------------------------------------------------------------

    private fun resolveActiveEditableHost(): WebDomElement? {
        val active = engine.document.activeElement
        if (active != null && isElementEditable(active)) {
            return findEditingHost(active) ?: active
        }
        val selNode = selectedRanges.firstOrNull()?.startContainer
        if (selNode != null && isNodeEditable(selNode)) {
            return findEditingHost(selNode)
        }
        val body = engine.document.body
        if (body != null && isElementEditable(body)) return body
        return null
    }

    private fun isNodeEditable(node: WebDomNode?): Boolean {
        val el = (node as? WebDomElement) ?: node?.parentElement ?: return false
        return isElementEditable(el)
    }

    private fun findEditingHost(node: WebDomNode?): WebDomElement? {
        val startEl = (node as? WebDomElement) ?: node?.parentElement ?: return null
        val doc = startEl.ownerDocument ?: engine.document
        if (doc.designMode.equals("on", ignoreCase = true) || engine.cssResolver.isDocumentInDesignMode(doc)) {
            return doc.body ?: doc.documentElement
        }
        if (!isElementEditable(startEl)) return null
        var cur: WebDomElement = startEl
        while (true) {
            val parent = cur.parentElement ?: break
            if (!isElementEditable(parent)) break
            cur = parent
        }
        return cur
    }

    private fun isPlainTextOnlyHost(host: WebDomElement): Boolean =
        host.getAttribute("contenteditable")?.trim()?.equals("plaintext-only", ignoreCase = true) == true

    private fun ensureEditableRange(targetHint: WebDomElement?): RangeModel? {
        val existing = selectedRanges.firstOrNull()
        if (existing != null && isNodeEditable(existing.startContainer) && existing.startContainer.isConnected) {
            return existing
        }
        val anchorEl = targetHint?.takeIf { isElementEditable(it) }
            ?: resolveActiveEditableHost()
            ?: return null
        val lastText = findLastTextNode(anchorEl)
        val range = if (lastText != null) {
            RangeModel(lastText, lastText.data.length, lastText, lastText.data.length)
        } else {
            RangeModel(anchorEl, anchorEl.childNodes.size, anchorEl, anchorEl.childNodes.size)
        }
        setSingleRange(range, forward = true)
        return range
    }

    private fun findLastTextNode(root: WebDomNode): WebDomText? {
        for (i in root.childNodes.lastIndex downTo 0) {
            val c = root.childNodes[i]
            if (c is WebDomText) return c
            findLastTextNode(c)?.let { return it }
        }
        return null
    }

    private fun findFirstTextNode(root: WebDomNode): WebDomText? {
        for (c in root.childNodes) {
            if (c is WebDomText) return c
            findFirstTextNode(c)?.let { return it }
        }
        return null
    }

    private fun selectAllInHost(host: WebDomElement) {
        val range = RangeModel(host, 0, host, nodeMaxOffset(host))
        setSingleRange(range, forward = true)
    }

    private fun insertPlainTextIntoRange(range: RangeModel, text: String) {
        if (!range.collapsed) {
            deleteRangeContents(range)
        }
        val container = range.startContainer
        val offset = range.startOffset.coerceIn(0, nodeMaxOffset(container))
        if (container is WebDomText) {
            val old = container.data
            val updated = old.substring(0, offset) + text + old.substring(offset)
            setCharacterData(container, updated)
            val newOff = offset + text.length
            range.startOffset = newOff
            range.endContainer = container
            range.endOffset = newOff
        } else {
            val prevChild = if (offset > 0) container.childNodes.getOrNull(offset - 1) else null
            if (prevChild is WebDomText) {
                val prevLen = prevChild.data.length
                setCharacterData(prevChild, prevChild.data + text)
                val newOff = prevLen + text.length
                range.startContainer = prevChild
                range.startOffset = newOff
                range.endContainer = prevChild
                range.endOffset = newOff
            } else {
                val doc = container.ownerDocument ?: engine.document
                val txtNode = doc.createTextNode(text)
                val ref = container.childNodes.getOrNull(offset)
                container.insertBefore(txtNode, ref)
                range.startContainer = txtNode
                range.startOffset = text.length
                range.endContainer = txtNode
                range.endOffset = text.length
            }
        }
    }

    private fun insertHtmlIntoRange(range: RangeModel, html: String, host: WebDomElement) {
        if (!range.collapsed) {
            deleteRangeContents(range)
        }
        val doc = host.ownerDocument ?: engine.document
        val ctx = (range.startContainer as? WebDomElement) ?: range.startContainer.parentElement ?: host
        val parsed = WebDomHtmlParser.parseFragment(html, ctx, doc)
        if (parsed.isEmpty()) return
        var lastInserted: WebDomNode? = null
        for (n in parsed.reversed()) {
            insertNodeIntoRange(range, n)
            if (lastInserted == null) lastInserted = n
        }
        val tail = lastInserted ?: parsed.last()
        val p = tail.parentNode
        if (p != null) {
            val idx = p.childNodes.indexOf(tail) + 1
            range.startContainer = p
            range.startOffset = idx
            range.endContainer = p
            range.endOffset = idx
        }
    }

    private fun insertLineBreakIntoRange(range: RangeModel) {
        if (!range.collapsed) {
            deleteRangeContents(range)
        }
        val doc = range.startContainer.ownerDocument ?: engine.document
        val br = doc.createElement("br")
        insertNodeIntoRange(range, br)
        val p = br.parentNode
        if (p != null) {
            val idx = p.childNodes.indexOf(br) + 1
            range.startContainer = p
            range.startOffset = idx
            range.endContainer = p
            range.endOffset = idx
        }
    }

    private fun performDeleteBackward(range: RangeModel, host: WebDomElement) {
        if (!range.collapsed) {
            deleteRangeContents(range)
            return
        }
        val container = range.startContainer
        val offset = range.startOffset
        if (container is WebDomText) {
            if (offset > 0) {
                val old = container.data
                setCharacterData(container, old.substring(0, offset - 1) + old.substring(offset))
                range.startOffset = offset - 1
                range.endContainer = container
                range.endOffset = offset - 1
                return
            }
            val prevText = findPreviousTextInHost(container, host)
            if (prevText != null && prevText.data.isNotEmpty()) {
                val old = prevText.data
                setCharacterData(prevText, old.dropLast(1))
                range.startContainer = prevText
                range.startOffset = prevText.data.length
                range.endContainer = prevText
                range.endOffset = prevText.data.length
                return
            }
        } else if (offset > 0) {
            val targetChild = container.childNodes.getOrNull(offset - 1)
            if (targetChild is WebDomText && targetChild.data.isNotEmpty()) {
                setCharacterData(targetChild, targetChild.data.dropLast(1))
                range.startContainer = targetChild
                range.startOffset = targetChild.data.length
                range.endContainer = targetChild
                range.endOffset = targetChild.data.length
            } else if (targetChild != null) {
                container.removeChild(targetChild)
                range.startOffset = offset - 1
                range.endOffset = offset - 1
            }
        }
    }

    private fun performDeleteForward(range: RangeModel, host: WebDomElement) {
        if (!range.collapsed) {
            deleteRangeContents(range)
            return
        }
        val container = range.startContainer
        val offset = range.startOffset
        if (container is WebDomText) {
            if (offset < container.data.length) {
                val old = container.data
                setCharacterData(container, old.substring(0, offset) + old.substring(offset + 1))
                range.endContainer = container
                range.endOffset = offset
                return
            }
            val nextText = findNextTextInHost(container, host)
            if (nextText != null && nextText.data.isNotEmpty()) {
                setCharacterData(nextText, nextText.data.substring(1))
                range.startContainer = nextText
                range.startOffset = 0
                range.endContainer = nextText
                range.endOffset = 0
                return
            }
        } else if (offset < container.childNodes.size) {
            val targetChild = container.childNodes[offset]
            if (targetChild is WebDomText && targetChild.data.isNotEmpty()) {
                setCharacterData(targetChild, targetChild.data.substring(1))
            } else {
                container.removeChild(targetChild)
            }
        }
    }

    private fun handleCaretNavigation(host: WebDomElement, key: String, shift: Boolean) {
        val range = ensureEditableRange(host) ?: return
        val fullText = host.textContent
        val currentLinear = computeLinearOffset(host, range.endContainer, range.endOffset).coerceIn(0, fullText.length)
        val anchorLinear = computeLinearOffset(host, range.startContainer, range.startOffset).coerceIn(0, fullText.length)

        val nextLinear = when (key) {
            "ArrowLeft" -> (currentLinear - 1).coerceAtLeast(0)
            "ArrowRight" -> (currentLinear + 1).coerceAtMost(fullText.length)
            "Home", "ArrowUp" -> 0
            "End", "ArrowDown" -> fullText.length
            else -> currentLinear
        }

        val (focusNode, focusOff) = resolveDomPositionFromLinearOffset(host, nextLinear)
        if (!shift) {
            setSingleRange(RangeModel(focusNode, focusOff, focusNode, focusOff), forward = true)
        } else {
            val (anchorNode, anchorOff) = resolveDomPositionFromLinearOffset(
                host,
                if (directionForward) anchorLinear else currentLinear
            )
            if (compareBoundaryPoints(anchorNode, anchorOff, focusNode, focusOff) <= 0) {
                setSingleRange(RangeModel(anchorNode, anchorOff, focusNode, focusOff), forward = true)
            } else {
                setSingleRange(RangeModel(focusNode, focusOff, anchorNode, anchorOff), forward = false)
            }
        }
    }

    private fun toggleInlineCommand(range: RangeModel, cmd: String): Boolean {
        val matchTags = when (cmd) {
            "bold" -> setOf("b", "strong")
            "italic" -> setOf("i", "em")
            "underline" -> setOf("u")
            "strikethrough" -> setOf("s", "strike", "del")
            else -> return false
        }
        val tagName = when (cmd) {
            "bold" -> "b"
            "italic" -> "i"
            "underline" -> "u"
            "strikethrough" -> "s"
            else -> return false
        }
        val existingTag = findAncestorByTags(range.startContainer, matchTags)
        if (existingTag != null && existingTag.contains(range.endContainer)) {
            val children = existingTag.childNodes.toList()
            val firstChild = children.firstOrNull()
            val lastChild = children.lastOrNull()
            val parent = existingTag.parentNode
            unwrapElementPreservingChildren(existingTag)
            if (firstChild != null && lastChild != null && parent != null) {
                val startIdx = parent.childNodes.indexOf(firstChild)
                val endIdx = parent.childNodes.indexOf(lastChild) + 1
                if (startIdx >= 0 && endIdx >= startIdx) {
                    range.startContainer = parent
                    range.startOffset = startIdx
                    range.endContainer = parent
                    range.endOffset = endIdx
                }
            }
            return true
        }
        val doc = range.startContainer.ownerDocument ?: engine.document
        val wrapper = doc.createElement(tagName)
        wrapRangeWithElement(range, wrapper)
        return true
    }

    private fun applyInlineStyleCommand(range: RangeModel, cmd: String, value: String): Boolean {
        val doc = range.startContainer.ownerDocument ?: engine.document
        val wrapper = if (cmd == "fontsize" && value.toIntOrNull() in 1..7) {
            doc.createElement("font").apply { setAttribute("size", value) }
        } else {
            val cssProp = when (cmd) {
                "forecolor" -> "color"
                "backcolor", "hilitecolor" -> "background-color"
                "fontname" -> "font-family"
                "fontsize" -> "font-size"
                else -> return false
            }
            val cssVal = if (cmd == "fontsize" && value.all { it.isDigit() }) "${value}px" else value
            doc.createElement("span").apply { setInlineStyleProperty(cssProp, cssVal) }
        }
        wrapRangeWithElement(range, wrapper)
        return true
    }

    private fun applyCreateLink(range: RangeModel, href: String): Boolean {
        val doc = range.startContainer.ownerDocument ?: engine.document
        val anchor = doc.createElement("a").apply { setAttribute("href", href) }
        if (range.collapsed) {
            anchor.appendChild(doc.createTextNode(href))
            insertNodeIntoRange(range, anchor)
            range.startContainer = anchor
            range.startOffset = 0
            range.endContainer = anchor
            range.endOffset = anchor.childNodes.size
        } else {
            wrapRangeWithElement(range, anchor)
        }
        return true
    }

    private fun wrapRangeWithElement(range: RangeModel, wrapper: WebDomElement) {
        if (range.collapsed) {
            insertNodeIntoRange(range, wrapper)
            range.startContainer = wrapper
            range.startOffset = 0
            range.endContainer = wrapper
            range.endOffset = 0
            return
        }
        val frag = extractRangeContents(range)
        wrapper.appendChild(frag)
        insertNodeIntoRange(range, wrapper)
        range.startContainer = wrapper
        range.startOffset = 0
        range.endContainer = wrapper
        range.endOffset = wrapper.childNodes.size
    }

    private fun removeAncestorTagFromRange(range: RangeModel, tags: Set<String>): Boolean {
        val textBefore = rangeToString(range)
        val sc = range.startContainer
        val ec = range.endContainer
        var firstKept: WebDomNode? = null
        var lastKept: WebDomNode? = null
        var cur: WebDomNode? = sc
        var removedAny = false
        while (cur != null) {
            val next = cur.parentNode
            if (cur is WebDomElement && cur.lowerTagName in tags) {
                if (firstKept == null) firstKept = cur.firstChild
                lastKept = cur.lastChild ?: lastKept
                unwrapElementPreservingChildren(cur)
                removedAny = true
            }
            cur = next
        }
        val targets = ArrayList<WebDomElement>()
        collectElementsInRange(range, targets)
        for (el in targets) {
            if (el.lowerTagName in tags && el.parentNode != null) {
                if (firstKept == null) firstKept = el.firstChild
                lastKept = el.lastChild ?: lastKept
                unwrapElementPreservingChildren(el)
                removedAny = true
            }
        }
        if (removedAny && (!sc.isConnected || !ec.isConnected)) {
            retargetRangeAfterUnwrap(range, firstKept, lastKept, textBefore)
        }
        return removedAny || true
    }

    private fun removeFormattingFromRange(range: RangeModel, host: WebDomElement): Boolean {
        val textBefore = rangeToString(range)
        val sc = range.startContainer
        val ec = range.endContainer
        var firstKept: WebDomNode? = null
        var lastKept: WebDomNode? = null

        fun stripElementIfFormatting(el: WebDomElement) {
            if (el === host || el.parentNode == null) return
            if (el.lowerTagName in INLINE_FORMAT_TAGS) {
                if (firstKept == null) firstKept = el.firstChild
                lastKept = el.lastChild ?: lastKept
                unwrapElementPreservingChildren(el)
            } else if (el.lowerTagName == "span") {
                for (prop in FORMAT_CSS_PROPS) {
                    el.removeInlineStyleProperty(prop)
                }
                if (el.inlineStyleMap.isEmpty() && el.attributesMap.keys.all { it == "style" }) {
                    if (firstKept == null) firstKept = el.firstChild
                    lastKept = el.lastChild ?: lastKept
                    unwrapElementPreservingChildren(el)
                }
            }
        }

        var cur: WebDomNode? = sc
        while (cur != null && cur !== host) {
            val next = cur.parentNode
            if (cur is WebDomElement) {
                stripElementIfFormatting(cur)
            }
            cur = next
        }
        val innerTargets = ArrayList<WebDomElement>()
        collectElementsInRange(range, innerTargets)
        for (el in innerTargets) {
            stripElementIfFormatting(el)
        }
        if (!sc.isConnected || !ec.isConnected) {
            retargetRangeAfterUnwrap(range, firstKept, lastKept, textBefore)
        }
        return true
    }

    private fun collectElementsInRange(range: RangeModel, out: MutableList<WebDomElement>) {
        val common = computeCommonAncestor(range.startContainer, range.endContainer)
        fun intersects(el: WebDomElement): Boolean {
            val parent = el.parentNode ?: return false
            val idx = parent.childNodes.indexOf(el)
            if (idx < 0) return false
            val beforeEnd = compareBoundaryPoints(parent, idx, range.endContainer, range.endOffset) < 0
            val afterStart = compareBoundaryPoints(parent, idx + 1, range.startContainer, range.startOffset) > 0
            return beforeEnd && afterStart
        }
        fun walk(n: WebDomNode) {
            for (c in n.childNodes.toList()) {
                if (c is WebDomElement && intersects(c)) {
                    out.add(c)
                    walk(c)
                }
            }
        }
        walk(common)
    }

    private fun retargetRangeAfterUnwrap(
        range: RangeModel,
        firstKept: WebDomNode?,
        lastKept: WebDomNode?,
        fallbackText: String
    ) {
        val anchor = firstKept?.takeIf { it.isConnected }
        val tail = lastKept?.takeIf { it.isConnected } ?: anchor
        val parent = anchor?.parentNode
        if (anchor != null && tail != null && parent != null) {
            val startIdx = parent.childNodes.indexOf(anchor)
            val endIdx = parent.childNodes.indexOf(tail) + 1
            if (startIdx >= 0 && endIdx >= startIdx) {
                range.startContainer = parent
                range.startOffset = startIdx
                range.endContainer = parent
                range.endOffset = endIdx
                return
            }
        }
        val body = engine.document.body ?: engine.document.documentElement ?: return
        if (fallbackText.isNotEmpty()) {
            val firstTxt = findFirstTextNode(body)
            if (firstTxt != null) {
                range.startContainer = firstTxt
                range.startOffset = 0
                range.endContainer = firstTxt
                range.endOffset = firstTxt.data.length
                return
            }
        }
        range.startContainer = body
        range.startOffset = 0
        range.endContainer = body
        range.endOffset = 0
    }

    private fun applyBlockAlignment(range: RangeModel, host: WebDomElement, align: String): Boolean {
        val block = findEnclosingBlock(range.startContainer, host) ?: host
        block.setInlineStyleProperty("text-align", align)
        return true
    }

    private fun applyFormatBlock(range: RangeModel, host: WebDomElement, tag: String): Boolean {
        val doc = host.ownerDocument ?: engine.document
        val existingBlock = findEnclosingBlock(range.startContainer, host)
        if (existingBlock != null && existingBlock !== host) {
            val replacement = doc.createElement(tag)
            for (c in existingBlock.childNodes.toList()) {
                existingBlock.removeChild(c)
                replacement.appendChild(c)
            }
            existingBlock.parentNode?.replaceChild(replacement, existingBlock)
            range.startContainer = replacement
            range.startOffset = 0
            range.endContainer = replacement
            range.endOffset = replacement.childNodes.size
            return true
        }
        val block = doc.createElement(tag)
        if (range.collapsed) {
            val movable = host.childNodes.toList()
            for (c in movable) {
                host.removeChild(c)
                block.appendChild(c)
            }
            host.appendChild(block)
            range.startContainer = block
            range.startOffset = 0
            range.endContainer = block
            range.endOffset = block.childNodes.size
        } else {
            wrapRangeWithElement(range, block)
        }
        return true
    }

    private fun toggleListAroundRange(range: RangeModel, host: WebDomElement, listTag: String): Boolean {
        val doc = host.ownerDocument ?: engine.document
        val existingList = findAncestorByTags(range.startContainer, setOf("ul", "ol"))
        if (existingList != null && host.contains(existingList)) {
            if (existingList.lowerTagName == listTag) {
                val parent = existingList.parentNode ?: return false
                val ref = existingList.nextSibling
                val extractedNodes = ArrayList<WebDomNode>()
                for (li in existingList.childNodes.toList()) {
                    if (li is WebDomElement && li.lowerTagName == "li") {
                        for (c in li.childNodes.toList()) {
                            li.removeChild(c)
                            extractedNodes.add(c)
                        }
                    } else {
                        existingList.removeChild(li)
                        extractedNodes.add(li)
                    }
                }
                parent.removeChild(existingList)
                for (n in extractedNodes) parent.insertBefore(n, ref)
                return true
            }
            val newList = doc.createElement(listTag)
            for (c in existingList.childNodes.toList()) {
                existingList.removeChild(c)
                newList.appendChild(c)
            }
            existingList.parentNode?.replaceChild(newList, existingList)
            return true
        }

        val listEl = doc.createElement(listTag)
        val liEl = doc.createElement("li")
        listEl.appendChild(liEl)
        if (range.collapsed) {
            val block = findEnclosingBlock(range.startContainer, host)
            if (block != null && block !== host) {
                for (c in block.childNodes.toList()) {
                    block.removeChild(c)
                    liEl.appendChild(c)
                }
                block.parentNode?.replaceChild(listEl, block)
            } else {
                val moved = host.childNodes.toList()
                for (c in moved) {
                    host.removeChild(c)
                    liEl.appendChild(c)
                }
                host.appendChild(listEl)
            }
        } else {
            val frag = extractRangeContents(range)
            liEl.appendChild(frag)
            insertNodeIntoRange(range, listEl)
        }
        range.startContainer = liEl
        range.startOffset = 0
        range.endContainer = liEl
        range.endOffset = liEl.childNodes.size
        return true
    }

    private fun hasInlineState(
        node: WebDomNode,
        tags: Set<String>,
        cssProp: String,
        predicate: (String) -> Boolean
    ): Boolean {
        var cur: WebDomNode? = node
        while (cur != null) {
            if (cur is WebDomElement) {
                if (cur.lowerTagName in tags) return true
                val styleVal = cur.getInlineStyleProperty(cssProp)
                if (styleVal.isNotEmpty() && predicate(styleVal)) return true
            }
            cur = cur.parentNode
        }
        return false
    }

    private fun resolveEnclosingTextAlign(node: WebDomNode): String {
        var cur: WebDomNode? = node
        while (cur != null) {
            if (cur is WebDomElement) {
                val align = cur.getInlineStyleProperty("text-align").lowercase()
                if (align.isNotEmpty()) return align
            }
            cur = cur.parentNode
        }
        return ""
    }

    private fun findNearestInlineStyle(node: WebDomNode, cssProp: String): String? {
        var cur: WebDomNode? = node
        while (cur != null) {
            if (cur is WebDomElement) {
                val v = cur.getInlineStyleProperty(cssProp)
                if (v.isNotEmpty()) return v
            }
            cur = cur.parentNode
        }
        return null
    }

    private fun findAncestorByTags(node: WebDomNode, tags: Set<String>): WebDomElement? {
        var cur: WebDomNode? = node
        while (cur != null) {
            if (cur is WebDomElement && cur.lowerTagName in tags) return cur
            cur = cur.parentNode
        }
        return null
    }

    private fun findEnclosingBlock(node: WebDomNode, host: WebDomElement?): WebDomElement? {
        var cur: WebDomNode? = node
        while (cur != null) {
            if (cur === host) return host
            if (cur is WebDomElement && cur.lowerTagName in BLOCK_TAGS) return cur
            cur = cur.parentNode
        }
        return host
    }

    private fun unwrapElementPreservingChildren(el: WebDomElement) {
        val parent = el.parentNode ?: return
        val children = el.childNodes.toList()
        for (c in children) {
            el.removeChild(c)
            parent.insertBefore(c, el)
        }
        parent.removeChild(el)
    }

    // -------------------------------------------------------------------------
    // Undo / Redo Stack
    // -------------------------------------------------------------------------

    private fun pushUndoSnapshot(host: WebDomElement) {
        val r = selectedRanges.firstOrNull()
        val anchorOff = if (r != null) computeLinearOffset(host, r.startContainer, r.startOffset) else 0
        val focusOff = if (r != null) computeLinearOffset(host, r.endContainer, r.endOffset) else anchorOff
        undoStack.add(UndoSnapshot(host, host.innerHTML, anchorOff, focusOff))
        if (undoStack.size > MAX_UNDO_ENTRIES) {
            undoStack.removeAt(0)
        }
        redoStack.clear()
    }

    private fun performUndo(): Boolean {
        if (undoStack.isEmpty()) return false
        val snap = undoStack.removeAt(undoStack.lastIndex)
        val r = selectedRanges.firstOrNull()
        val curAnchor = if (r != null) computeLinearOffset(snap.host, r.startContainer, r.startOffset) else 0
        val curFocus = if (r != null) computeLinearOffset(snap.host, r.endContainer, r.endOffset) else curAnchor
        redoStack.add(UndoSnapshot(snap.host, snap.host.innerHTML, curAnchor, curFocus))
        restoreSnapshot(snap)
        dispatchInputEvent(snap.host, "historyUndo", null)
        return true
    }

    private fun performRedo(): Boolean {
        if (redoStack.isEmpty()) return false
        val snap = redoStack.removeAt(redoStack.lastIndex)
        val r = selectedRanges.firstOrNull()
        val curAnchor = if (r != null) computeLinearOffset(snap.host, r.startContainer, r.startOffset) else 0
        val curFocus = if (r != null) computeLinearOffset(snap.host, r.endContainer, r.endOffset) else curAnchor
        undoStack.add(UndoSnapshot(snap.host, snap.host.innerHTML, curAnchor, curFocus))
        restoreSnapshot(snap)
        dispatchInputEvent(snap.host, "historyRedo", null)
        return true
    }

    private fun restoreSnapshot(snap: UndoSnapshot) {
        snap.host.innerHTML = snap.html
        val (sNode, sOff) = resolveDomPositionFromLinearOffset(snap.host, snap.anchorLinearOffset)
        val (eNode, eOff) = resolveDomPositionFromLinearOffset(snap.host, snap.focusLinearOffset)
        setSingleRange(RangeModel(sNode, sOff, eNode, eOff), forward = true)
    }

    private fun computeLinearOffset(root: WebDomNode, targetNode: WebDomNode, targetOffset: Int): Int {
        var acc = 0
        var found = false
        fun walk(n: WebDomNode) {
            if (found) return
            if (n === targetNode) {
                if (n is WebDomText) {
                    acc += targetOffset.coerceIn(0, n.data.length)
                } else {
                    val limit = targetOffset.coerceIn(0, n.childNodes.size)
                    for (i in 0 until limit) {
                        acc += n.childNodes[i].textContent.length
                    }
                }
                found = true
                return
            }
            if (n is WebDomText) {
                acc += n.data.length
            } else {
                for (c in n.childNodes) {
                    walk(c)
                    if (found) return
                }
            }
        }
        walk(root)
        return acc
    }

    private fun resolveDomPositionFromLinearOffset(root: WebDomNode, linearOffset: Int): Pair<WebDomNode, Int> {
        var remaining = linearOffset.coerceAtLeast(0)
        var lastText: WebDomText? = null
        fun walk(n: WebDomNode): Pair<WebDomNode, Int>? {
            if (n is WebDomText) {
                lastText = n
                if (remaining <= n.data.length) {
                    return n to remaining
                }
                remaining -= n.data.length
                return null
            }
            for (c in n.childNodes) {
                walk(c)?.let { return it }
            }
            return null
        }
        return walk(root) ?: (lastText?.let { it to it.data.length } ?: (root to root.childNodes.size))
    }

    private fun findPreviousTextInHost(current: WebDomText, host: WebDomElement): WebDomText? {
        val texts = ArrayList<WebDomText>()
        collectTextNodes(host, texts)
        val idx = texts.indexOf(current)
        return if (idx > 0) texts[idx - 1] else null
    }

    private fun findNextTextInHost(current: WebDomText, host: WebDomElement): WebDomText? {
        val texts = ArrayList<WebDomText>()
        collectTextNodes(host, texts)
        val idx = texts.indexOf(current)
        return if (idx >= 0 && idx + 1 < texts.size) texts[idx + 1] else null
    }

    private fun collectTextNodes(node: WebDomNode, out: MutableList<WebDomText>) {
        if (node is WebDomText) {
            out.add(node)
            return
        }
        for (c in node.childNodes) collectTextNodes(c, out)
    }

    // -------------------------------------------------------------------------
    // Core W3C Range Algorithms
    // -------------------------------------------------------------------------

    private fun wrapRangeModel(model: RangeModel): GenericObject {
        rangeToJs[model]?.let { return it }
        val js = GenericObject(rangeCtor, jsGlobal)
        rangeToJs[model] = js
        jsToRange[js] = model
        return js
    }

    private fun requireRange(obj: BaseObject?, method: String): RangeModel {
        if (obj == null) throwDomException("TypeError", "Invalid Range receiver in $method")
        return jsToRange[obj] ?: throwDomException("TypeError", "Illegal invocation in Range.$method")
    }

    private fun requireDomNode(obj: BaseObject?, method: String): WebDomNode =
        registry.unwrapNode(obj) ?: throwDomException("TypeError", "$method requires a DOM Node")

    private fun nodeMaxOffset(node: WebDomNode): Int = when (node) {
        is WebDomText -> node.data.length
        is WebDomComment -> node.data.length
        is WebDomDocumentType -> 0
        else -> node.childNodes.size
    }

    private fun validateOffset(node: WebDomNode, offset: Int): Int {
        if (node is WebDomDocumentType) {
            throwDomException("InvalidNodeTypeError", "Boundary node cannot be DocumentType")
        }
        val max = nodeMaxOffset(node)
        if (offset < 0 || offset > max) {
            throwDomException("IndexSizeError", "Offset $offset out of bounds [0, $max]")
        }
        return offset
    }

    private fun setRangeStart(r: RangeModel, node: WebDomNode, offset: Int) {
        val off = validateOffset(node, offset)
        val sameRoot = rootOf(node) === rootOf(r.endContainer)
        r.startContainer = node
        r.startOffset = off
        if (!sameRoot || compareBoundaryPoints(r.startContainer, r.startOffset, r.endContainer, r.endOffset) > 0) {
            r.endContainer = node
            r.endOffset = off
        }
    }

    private fun setRangeEnd(r: RangeModel, node: WebDomNode, offset: Int) {
        val off = validateOffset(node, offset)
        val sameRoot = rootOf(node) === rootOf(r.startContainer)
        r.endContainer = node
        r.endOffset = off
        if (!sameRoot || compareBoundaryPoints(r.startContainer, r.startOffset, r.endContainer, r.endOffset) > 0) {
            r.startContainer = node
            r.startOffset = off
        }
    }

    private fun rootOf(node: WebDomNode): WebDomNode {
        var cur = node
        while (cur.parentNode != null) cur = cur.parentNode!!
        return cur
    }

    private fun pathFromRoot(node: WebDomNode): List<WebDomNode> {
        val path = ArrayList<WebDomNode>()
        var cur: WebDomNode? = node
        while (cur != null) {
            path.add(cur)
            cur = cur.parentNode
        }
        path.reverse()
        return path
    }

    private fun computeCommonAncestor(a: WebDomNode, b: WebDomNode): WebDomNode {
        val pathA = pathFromRoot(a)
        val pathB = pathFromRoot(b)
        val limit = minOf(pathA.size, pathB.size)
        var common = pathA[0]
        for (i in 0 until limit) {
            if (pathA[i] === pathB[i]) common = pathA[i] else break
        }
        return common
    }

    private fun compareBoundaryPoints(
        nodeA: WebDomNode,
        offA: Int,
        nodeB: WebDomNode,
        offB: Int
    ): Int {
        if (nodeA === nodeB) return offA.compareTo(offB).coerceIn(-1, 1)
        val pathA = pathFromRoot(nodeA)
        val pathB = pathFromRoot(nodeB)
        if (pathA[0] !== pathB[0]) {
            throwDomException("WrongDocumentError", "Boundary points are in different document trees")
        }
        var commonIdx = 0
        val limit = minOf(pathA.size, pathB.size)
        while (commonIdx + 1 < limit && pathA[commonIdx + 1] === pathB[commonIdx + 1]) {
            commonIdx++
        }
        if (commonIdx == pathA.lastIndex) {
            val childIdx = nodeA.childNodes.indexOf(pathB[commonIdx + 1])
            return if (offA <= childIdx) -1 else 1
        }
        if (commonIdx == pathB.lastIndex) {
            val childIdx = nodeB.childNodes.indexOf(pathA[commonIdx + 1])
            return if (childIdx < offB) -1 else 1
        }
        val common = pathA[commonIdx]
        val idxA = common.childNodes.indexOf(pathA[commonIdx + 1])
        val idxB = common.childNodes.indexOf(pathB[commonIdx + 1])
        return idxA.compareTo(idxB).coerceIn(-1, 1)
    }

    private fun deleteRangeContents(r: RangeModel) {
        processRangeContents(r, extract = false, deleteOnly = true)
    }

    private fun extractRangeContents(r: RangeModel): WebDomDocumentFragment {
        return processRangeContents(r, extract = true, deleteOnly = false)
            ?: (r.startContainer.ownerDocument ?: engine.document).createDocumentFragment()
    }

    private fun cloneRangeContents(r: RangeModel): WebDomDocumentFragment {
        return processRangeContents(r, extract = false, deleteOnly = false)
            ?: (r.startContainer.ownerDocument ?: engine.document).createDocumentFragment()
    }

    private fun processRangeContents(
        r: RangeModel,
        extract: Boolean,
        deleteOnly: Boolean
    ): WebDomDocumentFragment? {
        val doc = r.startContainer.ownerDocument ?: engine.document
        val frag = if (!deleteOnly) doc.createDocumentFragment() else null
        if (r.collapsed) return frag

        val sc = r.startContainer
        val so = r.startOffset.coerceIn(0, nodeMaxOffset(sc))
        val ec = r.endContainer
        val eo = r.endOffset.coerceIn(0, nodeMaxOffset(ec))

        if (sc === ec) {
            if (sc is WebDomText || sc is WebDomComment) {
                val full = sc.textContent
                val sub = full.substring(so, eo)
                if (frag != null) {
                    frag.appendChild(if (sc is WebDomComment) doc.createComment(sub) else doc.createTextNode(sub))
                }
                if (extract || deleteOnly) {
                    setCharacterData(sc, full.substring(0, so) + full.substring(eo))
                    r.endOffset = so
                }
                return frag
            }
            val slice = sc.childNodes.subList(so, eo).toList()
            for (c in slice) {
                if (extract) {
                    sc.removeChild(c)
                    frag?.appendChild(c)
                } else if (deleteOnly) {
                    sc.removeChild(c)
                } else {
                    frag?.appendChild(c.cloneNode(true))
                }
            }
            if (extract || deleteOnly) {
                r.endOffset = so
            }
            return frag
        }

        val common = computeCommonAncestor(sc, ec)
        val pathA = pathFromRoot(sc)
        val pathB = pathFromRoot(ec)
        val commonDepth = pathA.indexOf(common)
        val startChain = pathA.subList(commonDepth, pathA.size)
        val endChain = pathB.subList(commonDepth, pathB.size)

        val firstPartial = if (sc === common) null else startChain[1]
        val lastPartial = if (ec === common) null else endChain[1]

        val midStartIdx = if (firstPartial == null) so else common.childNodes.indexOf(firstPartial) + 1
        val midEndIdx = if (lastPartial == null) eo else common.childNodes.indexOf(lastPartial)
        val midNodes = if (midStartIdx < midEndIdx) {
            common.childNodes.subList(midStartIdx, midEndIdx).toList()
        } else {
            emptyList()
        }

        fun buildLeft(depth: Int): WebDomNode? {
            val cur = startChain[depth]
            if (depth == startChain.lastIndex) {
                if (cur is WebDomText || cur is WebDomComment) {
                    val full = cur.textContent
                    val tail = full.substring(so)
                    if (extract || deleteOnly) {
                        setCharacterData(cur, full.substring(0, so))
                    }
                    return if (!deleteOnly) {
                        if (cur is WebDomComment) doc.createComment(tail) else doc.createTextNode(tail)
                    } else null
                }
                val cloneEl = if (!deleteOnly) cur.cloneNode(false) else null
                val kids = cur.childNodes.subList(so, cur.childNodes.size).toList()
                for (k in kids) {
                    if (extract) {
                        cur.removeChild(k)
                        cloneEl?.appendChild(k)
                    } else if (deleteOnly) {
                        cur.removeChild(k)
                    } else {
                        cloneEl?.appendChild(k.cloneNode(true))
                    }
                }
                return cloneEl
            }
            val subChild = buildLeft(depth + 1)
            val nextIdx = cur.childNodes.indexOf(startChain[depth + 1])
            val cloneEl = if (!deleteOnly) cur.cloneNode(false) else null
            if (subChild != null) cloneEl?.appendChild(subChild)
            val trailing = cur.childNodes.subList(nextIdx + 1, cur.childNodes.size).toList()
            for (t in trailing) {
                if (extract) {
                    cur.removeChild(t)
                    cloneEl?.appendChild(t)
                } else if (deleteOnly) {
                    cur.removeChild(t)
                } else {
                    cloneEl?.appendChild(t.cloneNode(true))
                }
            }
            return cloneEl
        }

        fun buildRight(depth: Int): WebDomNode? {
            val cur = endChain[depth]
            if (depth == endChain.lastIndex) {
                if (cur is WebDomText || cur is WebDomComment) {
                    val full = cur.textContent
                    val head = full.substring(0, eo)
                    if (extract || deleteOnly) {
                        setCharacterData(cur, full.substring(eo))
                    }
                    return if (!deleteOnly) {
                        if (cur is WebDomComment) doc.createComment(head) else doc.createTextNode(head)
                    } else null
                }
                val cloneEl = if (!deleteOnly) cur.cloneNode(false) else null
                val kids = cur.childNodes.subList(0, eo).toList()
                for (k in kids) {
                    if (extract) {
                        cur.removeChild(k)
                        cloneEl?.appendChild(k)
                    } else if (deleteOnly) {
                        cur.removeChild(k)
                    } else {
                        cloneEl?.appendChild(k.cloneNode(true))
                    }
                }
                return cloneEl
            }
            val nextIdx = cur.childNodes.indexOf(endChain[depth + 1])
            val cloneEl = if (!deleteOnly) cur.cloneNode(false) else null
            val leading = cur.childNodes.subList(0, nextIdx).toList()
            for (l in leading) {
                if (extract) {
                    cur.removeChild(l)
                    cloneEl?.appendChild(l)
                } else if (deleteOnly) {
                    cur.removeChild(l)
                } else {
                    cloneEl?.appendChild(l.cloneNode(true))
                }
            }
            val subChild = buildRight(depth + 1)
            if (subChild != null) cloneEl?.appendChild(subChild)
            return cloneEl
        }

        val leftOut = if (firstPartial != null) buildLeft(1) else null
        val midOut = if (!deleteOnly) {
            midNodes.map { if (extract) { common.removeChild(it); it } else it.cloneNode(true) }
        } else {
            for (m in midNodes) common.removeChild(m)
            emptyList()
        }
        val rightOut = if (lastPartial != null) buildRight(1) else null

        if (frag != null) {
            if (leftOut != null) frag.appendChild(leftOut)
            for (m in midOut) frag.appendChild(m)
            if (rightOut != null) frag.appendChild(rightOut)
        }

        if (extract || deleteOnly) {
            val collapseOffset = when {
                sc === common -> so
                firstPartial != null -> common.childNodes.indexOf(firstPartial) + 1
                else -> 0
            }.coerceIn(0, common.childNodes.size)
            r.startContainer = common
            r.startOffset = collapseOffset
            r.endContainer = common
            r.endOffset = collapseOffset
        }
        return frag
    }

    private fun insertNodeIntoRange(r: RangeModel, node: WebDomNode) {
        val sc = r.startContainer
        val so = r.startOffset.coerceIn(0, nodeMaxOffset(sc))
        if (node === sc || node.contains(sc)) {
            throwDomException("HierarchyRequestError", "Cannot insert node into itself or its descendant")
        }
        if (sc is WebDomText) {
            val parent = sc.parentNode ?: return
            when {
                so == 0 -> parent.insertBefore(node, sc)
                so >= sc.data.length -> parent.insertBefore(node, sc.nextSibling)
                else -> {
                    val tail = sc.splitText(so)
                    parent.insertBefore(node, tail)
                }
            }
        } else {
            val ref = sc.childNodes.getOrNull(so)
            val wasCollapsed = r.collapsed
            val addedCount = if (node is WebDomDocumentFragment) node.childNodes.size else 1
            sc.insertBefore(node, ref)
            if (wasCollapsed) {
                r.endContainer = sc
                r.endOffset = (so + addedCount).coerceIn(0, sc.childNodes.size)
            }
        }
    }

    private fun surroundRangeContents(r: RangeModel, newParent: WebDomNode) {
        if (newParent is WebDomText || newParent is WebDomDocument || newParent is WebDomDocumentType || newParent is WebDomDocumentFragment) {
            throwDomException("InvalidNodeTypeError", "surroundContents requires an Element parent")
        }
        val common = computeCommonAncestor(r.startContainer, r.endContainer)
        fun hasPartialNonText(boundaryNode: WebDomNode): Boolean {
            var cur: WebDomNode? = boundaryNode
            while (cur != null && cur !== common) {
                if (cur !== boundaryNode || cur !is WebDomText) {
                    if (cur.parentNode !== common || cur !is WebDomText) return true
                }
                cur = cur.parentNode
            }
            return false
        }
        if (r.startContainer !== r.endContainer && (hasPartialNonText(r.startContainer) || hasPartialNonText(r.endContainer))) {
            throwDomException("InvalidStateError", "Range partially selects a non-Text node")
        }
        val frag = extractRangeContents(r)
        for (c in newParent.childNodes.toList()) {
            newParent.removeChild(c)
        }
        insertNodeIntoRange(r, newParent)
        newParent.appendChild(frag)
        val parent = newParent.parentNode
        if (parent != null) {
            val idx = parent.childNodes.indexOf(newParent)
            r.startContainer = parent
            r.startOffset = idx
            r.endContainer = parent
            r.endOffset = idx + 1
        }
    }

    private fun rangeToString(r: RangeModel): String {
        if (r.collapsed) return ""
        val sc = r.startContainer
        val so = r.startOffset.coerceIn(0, nodeMaxOffset(sc))
        val ec = r.endContainer
        val eo = r.endOffset.coerceIn(0, nodeMaxOffset(ec))
        if (sc === ec && sc is WebDomText) {
            return sc.data.substring(so, eo)
        }
        val common = computeCommonAncestor(sc, ec)
        val sb = StringBuilder()
        var inRange = (sc === common && so == 0)
        var done = false

        fun walk(node: WebDomNode) {
            if (done) return
            if (node === sc && node is WebDomText) {
                val endIdx = if (node === ec) eo else node.data.length
                sb.append(node.data.substring(so, endIdx))
                inRange = true
                if (node === ec) done = true
                return
            }
            if (node === ec && node is WebDomText) {
                sb.append(node.data.substring(0, eo))
                done = true
                return
            }
            if (node is WebDomText) {
                if (inRange) sb.append(node.data)
                return
            }
            val children = node.childNodes
            for (i in children.indices) {
                if (done) return
                if (node === sc && i == so) inRange = true
                if (node === ec && i == eo) {
                    done = true
                    return
                }
                walk(children[i])
            }
            if (node === sc && so >= children.size) inRange = true
            if (node === ec && eo >= children.size) done = true
        }
        walk(common)
        return sb.toString()
    }

    private fun computeRangeClientRects(r: RangeModel): List<WebAlienDocumentEngine.DomRect> {
        val els = LinkedHashSet<WebDomElement>()
        val scEl = (r.startContainer as? WebDomElement) ?: r.startContainer.parentElement
        val ecEl = (r.endContainer as? WebDomElement) ?: r.endContainer.parentElement
        if (scEl != null) els.add(scEl)
        if (ecEl != null) els.add(ecEl)
        if (els.isEmpty()) return emptyList()
        return els.map { engine.computeDomRect(it) }
    }

    private fun mergeRects(rects: List<WebAlienDocumentEngine.DomRect>): WebAlienDocumentEngine.DomRect {
        if (rects.isEmpty()) return WebAlienDocumentEngine.DomRect(0.0, 0.0, 0.0, 0.0)
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (r in rects) {
            if (r.left < minX) minX = r.left
            if (r.top < minY) minY = r.top
            if (r.right > maxX) maxX = r.right
            if (r.bottom > maxY) maxY = r.bottom
        }
        return WebAlienDocumentEngine.DomRect(minX, minY, (maxX - minX).coerceAtLeast(0.0), (maxY - minY).coerceAtLeast(0.0))
    }

    private fun rectToJs(r: WebAlienDocumentEngine.DomRect): GenericObject =
        GenericObject(jsGlobal).apply {
            set("x", jsGlobal.wrap(r.x))
            set("y", jsGlobal.wrap(r.y))
            set("width", jsGlobal.wrap(r.width))
            set("height", jsGlobal.wrap(r.height))
            set("top", jsGlobal.wrap(r.top))
            set("left", jsGlobal.wrap(r.left))
            set("right", jsGlobal.wrap(r.right))
            set("bottom", jsGlobal.wrap(r.bottom))
        }

    // -------------------------------------------------------------------------
    // Selection & Event helpers
    // -------------------------------------------------------------------------

    private fun setSingleRange(range: RangeModel, forward: Boolean) {
        selectedRanges.clear()
        selectedRanges.add(range)
        directionForward = forward
        notifySelectionChanged()
    }

    private fun computeSelectionString(): String {
        if (selectedRanges.isEmpty()) return ""
        return selectedRanges.joinToString("") { rangeToString(it) }
    }

    private fun notifySelectionChanged() {
        if (isDispatchingSelectionChange) return
        isDispatchingSelectionChange = true
        try {
            events.dispatchSimpleEvent(engine.document, "selectionchange", bubbles = false, cancelable = false)
        } finally {
            isDispatchingSelectionChange = false
        }
    }

    private fun dispatchBeforeInputEvent(target: WebDomElement, inputType: String, data: String?): Boolean {
        val initDict = GenericObject(jsGlobal).apply {
            set("bubbles", jsGlobal.wrap(true))
            set("cancelable", jsGlobal.wrap(true))
            set("composed", jsGlobal.wrap(true))
            set("inputType", jsGlobal.wrap(inputType))
            set("data", if (data != null) jsGlobal.wrap(data) else Null)
        }
        val ctor = jsGlobal.get("InputEvent", Scopable.OR_NULL) as? BaseFunction
        val evt = (ctor?.construct(jsGlobal.wrap("beforeinput"), initDict) as? GenericObject)
            ?: events.createSimpleEvent("beforeinput", bubbles = true, cancelable = true, composed = true)
        evt.set("isTrusted", jsGlobal.wrap(true))
        return events.dispatchEventObject(target, evt)
    }

    private fun dispatchInputEvent(target: WebDomElement, inputType: String, data: String?) {
        val initDict = GenericObject(jsGlobal).apply {
            set("bubbles", jsGlobal.wrap(true))
            set("cancelable", jsGlobal.wrap(false))
            set("composed", jsGlobal.wrap(true))
            set("inputType", jsGlobal.wrap(inputType))
            set("data", if (data != null) jsGlobal.wrap(data) else Null)
        }
        val ctor = jsGlobal.get("InputEvent", Scopable.OR_NULL) as? BaseFunction
        val evt = (ctor?.construct(jsGlobal.wrap("input"), initDict) as? GenericObject)
            ?: events.createSimpleEvent("input", bubbles = true, cancelable = false, composed = true)
        evt.set("isTrusted", jsGlobal.wrap(true))
        events.dispatchEventObject(target, evt)
    }

    private fun setCharacterData(node: WebDomNode, newData: String) {
        val oldData = node.textContent
        when (node) {
            is WebDomText -> node.data = newData
            is WebDomComment -> node.data = newData
            else -> return
        }
        node.ownerDocument?.recordMutation(
            WebDomMutationRecord(type = "characterData", target = node, oldValue = oldData)
        )
        if (node.isConnected) {
            node.ownerDocument?.notifyDomChanged()
        }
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

    private fun throwDomException(name: String, message: String): Nothing {
        val ctor = jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction
        val errObj = ctor?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name)) ?: jsGlobal.wrap("$name: $message")
        throw JSError.Thrown(errObj)
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
