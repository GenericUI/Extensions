package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomComment
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocumentFragment
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocumentType
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomNode
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomShadowRoot
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomText
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Or
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Scope
import com.nexustools.njs.runtime.Undefined

/**
 * Identity-preserving NJS wrapper cache (`WebDomNode <-> GenericObject`) providing W3C `Node`,
 * `Element`, `HTMLElement`, `Text`, `Comment`, `DocumentFragment`, `ShadowRoot`, `Document`,
 * `classList`, `dataset`, inline `style`, HTML5 form controls & validation, `<template>`, tables,
 * and dynamic `<canvas>` / `<img>` / `<iframe>` / plugin element hooks.
 */
class NjsDomNodeRegistry(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine,
    private val events: NjsDomEventSystem
) {
    companion object {
        private val GLOBAL_EVENT_HANDLERS: List<String> = listOf(
            "oninput", "onchange", "oninvalid", "onerror", "onload", "onclick",
            "onkeydown", "onkeyup", "onkeypress",
            "onmousedown", "onmouseup", "onmousemove",
            "onfocus", "onblur", "onsubmit", "onreset",
            "ondrag", "ondragstart", "ondragenter", "ondragover", "ondragleave", "ondragend", "ondrop",
            "oncopy", "oncut", "onpaste",
            "onpointerdown", "onpointerup", "onpointermove",
            "onscroll", "onresize", "onhashchange", "onpopstate", "onmessage",
            "ontoggle", "onclose"
        )
        private val GLOBAL_EVENT_HANDLER_SET: Set<String> = GLOBAL_EVENT_HANDLERS.toSet()

        private val SUPPORTED_LINK_REL_TOKENS: Set<String> = setOf(
            "stylesheet", "icon", "dns-prefetch", "prefetch", "preconnect", "preload", "modulepreload", "canonical"
        )

        private val SUPPORTED_IFRAME_SANDBOX_TOKENS: Set<String> = setOf(
            "allow-downloads", "allow-forms", "allow-modals", "allow-orientation-lock",
            "allow-pointer-lock", "allow-popups", "allow-popups-to-escape-sandbox",
            "allow-presentation", "allow-same-origin", "allow-scripts",
            "allow-top-navigation", "allow-top-navigation-by-user-activation",
            "allow-top-navigation-to-custom-protocols"
        )

        private val STANDARD_HTML_TAGS: Set<String> = setOf(
            "a", "abbr", "acronym", "address", "area", "article", "aside", "audio",
            "b", "base", "bdi", "bdo", "big", "blockquote", "body", "br", "button",
            "canvas", "caption", "center", "cite", "code", "col", "colgroup",
            "data", "datalist", "dd", "del", "details", "dfn", "dialog", "dir", "div", "dl", "dt",
            "em", "embed", "fieldset", "figcaption", "figure", "font", "footer", "form",
            "frame", "frameset", "h1", "h2", "h3", "h4", "h5", "h6", "head", "header", "hgroup", "hr", "html",
            "i", "iframe", "img", "input", "ins", "kbd", "label", "legend", "li", "link", "listing",
            "main", "map", "mark", "marquee", "menu", "menuitem", "meta", "meter",
            "nav", "nobr", "noembed", "noframes", "noscript", "object", "ol", "optgroup", "option", "output",
            "p", "param", "picture", "plaintext", "pre", "progress", "q",
            "rb", "rp", "rt", "rtc", "ruby", "s", "samp", "script", "search", "section", "select",
            "slot", "small", "source", "span", "strike", "strong", "style", "sub", "summary", "sup",
            "table", "tbody", "td", "template", "textarea", "tfoot", "th", "thead", "time", "title", "tr", "track", "tt",
            "u", "ul", "var", "video", "wbr", "xmp"
        )

        private val WHITESPACE_SPLIT_REGEX = Regex("\\s+")
    }

    private val domToJs = LinkedHashMap<WebDomNode, GenericObject>()
    private val jsToDom = LinkedHashMap<BaseObject, WebDomNode>()
    private val outputDefaultValues = LinkedHashMap<WebDomElement, String>()
    private val outputValueDirtied = HashSet<WebDomElement>()
    private val dialogReturnValues = LinkedHashMap<WebDomElement, String>()
    private val explicitEventHandlers = LinkedHashMap<Any, MutableMap<String, BaseObject>>()
    private val compiledAttrEventHandlers = LinkedHashMap<WebDomElement, MutableMap<String, BaseFunction>>()
    private val docDesignMode = LinkedHashMap<WebDomDocument, String>()

    var windowObject: GenericObject = jsGlobal
    var canvasContextFactory: ((WebDomElement, String, BaseObject?) -> BaseObject)? = null
    var canvasTransferOffscreenHandler: ((WebDomElement) -> BaseObject)? = null
    var elementAnimateHandler: ((WebDomElement, BaseObject, BaseObject) -> BaseObject)? = null
    var elementGetAnimationsHandler: ((WebDomElement) -> GenericArray)? = null
    var documentTimelineProvider: (() -> BaseObject?)? = null
    var documentGetAnimationsHandler: (() -> GenericArray)? = null
    var imageBindHook: ((WebDomElement, GenericObject) -> Unit)? = null
    var iframeBindHook: ((WebDomElement, GenericObject) -> Unit)? = null
    var anchorBindHook: ((WebDomElement, GenericObject) -> Unit)? = null
    var geometryBindHook: ((WebDomElement, GenericObject) -> Unit)? = null
    var documentCssomBindHook: ((WebDomDocument, GenericObject) -> Unit)? = null
    var documentFontsBindHook: ((WebDomDocument, GenericObject) -> Unit)? = null
    var linkBindHook: ((WebDomElement, GenericObject) -> Unit)? = null
    var shadowCssomBindHook: ((WebDomShadowRoot, GenericObject) -> Unit)? = null
    var locationObject: BaseObject? = null
    var documentReferrer: String = ""
    internal var customElementsRegistry: NjsCustomElementsRegistry? = null
    private val registeredTagConstructors = LinkedHashMap<String, BaseFunction>()
    private val elementBindHooks = LinkedHashMap<String, MutableList<(WebDomElement, GenericObject) -> Unit>>()

    init {
        events.nodeResolver = { node -> wrapNode(node) }
        events.reverseNodeResolver = { js -> jsToDom[js] }
        events.onFormSubmit = { formEl ->
            val allowed = events.dispatchSimpleEvent(formEl, "submit", bubbles = true, cancelable = true)
            @Suppress("UNUSED_VARIABLE")
            val unused = allowed
        }
        events.onResetElement = { el ->
            if (el.lowerTagName == "output") {
                outputValueDirtied.remove(el)
                outputDefaultValues[el]?.let { el.textContent = it }
            }
        }
    }

    private val htmlTagConstructors = LinkedHashMap<String, BaseFunction>()

    fun installConstructors() {
        val eventTargetCtor = jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction
        val nodeCtor = markerCtor("Node", eventTargetCtor)
        val elemCtor = markerCtor("Element", nodeCtor)
        val htmlElemCtor = object : AbstractFunction(jsGlobal) {
            init {
                (prototype() as? GenericObject)?.setPrototypeOf(elemCtor.prototype())
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                if (_this is GenericObject) {
                    return customElementsRegistry?.handleHtmlElementSuperConstruct(_this) ?: _this
                }
                return _this
            }
            override fun construct(vararg params: BaseObject): BaseObject {
                throw JSError.JavaException("TypeError", "Illegal constructor")
            }
            override fun name(): String = "HTMLElement"
        }
        val docCtor = markerCtor("Document", nodeCtor)
        val htmlDocCtor = markerCtor("HTMLDocument", docCtor)
        val xmlDocCtor = markerCtor("XMLDocument", docCtor)
        val fragCtor = markerCtor("DocumentFragment", nodeCtor)
        val shadowCtor = markerCtor("ShadowRoot", fragCtor)
        val charDataCtor = markerCtor("CharacterData", nodeCtor)
        val textCtor = markerCtor("Text", charDataCtor)
        val commentCtor = markerCtor("Comment", charDataCtor)
        val cdataCtor = markerCtor("CDATASection", textCtor)
        val procInstrCtor = markerCtor("ProcessingInstruction", charDataCtor)
        val docTypeCtor = markerCtor("DocumentType", nodeCtor)
        val attrCtor = markerCtor("Attr", nodeCtor)
        val svgElemCtor = markerCtor("SVGElement", elemCtor)
        val svgSvgElemCtor = markerCtor("SVGSVGElement", svgElemCtor)
        val svgAnimatedStringCtor = markerCtor("SVGAnimatedString")

        jsGlobal.setHidden("Node", nodeCtor)
        jsGlobal.setHidden("Element", elemCtor)
        jsGlobal.setHidden("HTMLElement", htmlElemCtor)
        jsGlobal.setHidden("SVGElement", svgElemCtor)
        jsGlobal.setHidden("SVGSVGElement", svgSvgElemCtor)
        jsGlobal.setHidden("SVGAnimatedString", svgAnimatedStringCtor)
        jsGlobal.setHidden("Document", docCtor)
        jsGlobal.setHidden("HTMLDocument", htmlDocCtor)
        jsGlobal.setHidden("XMLDocument", xmlDocCtor)
        jsGlobal.setHidden("DocumentFragment", fragCtor)
        jsGlobal.setHidden("ShadowRoot", shadowCtor)
        jsGlobal.setHidden("CharacterData", charDataCtor)
        jsGlobal.setHidden("Text", textCtor)
        jsGlobal.setHidden("Comment", commentCtor)
        jsGlobal.setHidden("CDATASection", cdataCtor)
        jsGlobal.setHidden("ProcessingInstruction", procInstrCtor)
        jsGlobal.setHidden("DocumentType", docTypeCtor)
        jsGlobal.setHidden("Attr", attrCtor)

        installNodePrototypeMethods(nodeCtor)
        installElementPrototypeMethods(elemCtor)
        installHtmlElementPrototypeProperties(htmlElemCtor)
        installSvgElementPrototypeProperties(svgElemCtor, svgAnimatedStringCtor)
        installGlobalEventHandlers(htmlElemCtor.prototype() as GenericObject)
        installGlobalEventHandlers(svgElemCtor.prototype() as GenericObject)
        installGlobalEventHandlers(docCtor.prototype() as GenericObject)
        installGlobalEventHandlers(windowObject)
        installFragmentPrototypeMethods(fragCtor)
        installDocumentPrototypeMethods(docCtor)

        for (collectionName in listOf("NodeList", "HTMLCollection", "NamedNodeMap", "DOMTokenList")) {
            jsGlobal.setHidden(collectionName, markerCtor(collectionName))
        }

        val tagToHtmlCtorSpec = listOf(
            "HTMLTemplateElement" to listOf("template"),
            "HTMLSlotElement" to listOf("slot"),
            "HTMLStyleElement" to listOf("style"),
            "HTMLScriptElement" to listOf("script"),
            "HTMLLinkElement" to listOf("link"),
            "HTMLMetaElement" to listOf("meta"),
            "HTMLTitleElement" to listOf("title"),
            "HTMLBaseElement" to listOf("base"),
            "HTMLHtmlElement" to listOf("html"),
            "HTMLHeadElement" to listOf("head"),
            "HTMLBodyElement" to listOf("body"),
            "HTMLDivElement" to listOf("div"),
            "HTMLSpanElement" to listOf("span"),
            "HTMLParagraphElement" to listOf("p"),
            "HTMLHeadingElement" to listOf("h1", "h2", "h3", "h4", "h5", "h6"),
            "HTMLAnchorElement" to listOf("a"),
            "HTMLImageElement" to listOf("img"),
            "HTMLPictureElement" to listOf("picture"),
            "HTMLTimeElement" to listOf("time"),
            "HTMLDataElement" to listOf("data"),
            "HTMLDetailsElement" to listOf("details"),
            "HTMLDialogElement" to listOf("dialog"),
            "HTMLFieldSetElement" to listOf("fieldset"),
            "HTMLDataListElement" to listOf("datalist"),
            "HTMLOutputElement" to listOf("output"),
            "HTMLProgressElement" to listOf("progress"),
            "HTMLMeterElement" to listOf("meter"),
            "HTMLInputElement" to listOf("input"),
            "HTMLTextAreaElement" to listOf("textarea"),
            "HTMLSelectElement" to listOf("select"),
            "HTMLOptionElement" to listOf("option"),
            "HTMLButtonElement" to listOf("button"),
            "HTMLFormElement" to listOf("form"),
            "HTMLIFrameElement" to listOf("iframe"),
            "HTMLSourceElement" to listOf("source"),
            "HTMLCanvasElement" to listOf("canvas"),
            "HTMLUListElement" to listOf("ul"),
            "HTMLOListElement" to listOf("ol"),
            "HTMLLIElement" to listOf("li"),
            "HTMLTableElement" to listOf("table"),
            "HTMLTableRowElement" to listOf("tr"),
            "HTMLTableCellElement" to listOf("td", "th"),
            "HTMLUnknownElement" to emptyList()
        )
        htmlTagConstructors.clear()
        for ((ctorName, tags) in tagToHtmlCtorSpec) {
            val subCtor = markerCtor(ctorName, htmlElemCtor)
            jsGlobal.setHidden(ctorName, subCtor)
            for (t in tags) htmlTagConstructors[t] = subCtor
        }

        val nodeFilterObj = GenericObject(jsGlobal).apply {
            setHidden("SHOW_ALL", jsGlobal.wrap(-1.0))
            setHidden("SHOW_ELEMENT", jsGlobal.wrap(1.0))
            setHidden("SHOW_ATTRIBUTE", jsGlobal.wrap(2.0))
            setHidden("SHOW_TEXT", jsGlobal.wrap(4.0))
            setHidden("SHOW_CDATA_SECTION", jsGlobal.wrap(8.0))
            setHidden("SHOW_ENTITY_REFERENCE", jsGlobal.wrap(16.0))
            setHidden("SHOW_ENTITY", jsGlobal.wrap(32.0))
            setHidden("SHOW_PROCESSING_INSTRUCTION", jsGlobal.wrap(64.0))
            setHidden("SHOW_COMMENT", jsGlobal.wrap(128.0))
            setHidden("SHOW_DOCUMENT", jsGlobal.wrap(256.0))
            setHidden("SHOW_DOCUMENT_TYPE", jsGlobal.wrap(512.0))
            setHidden("SHOW_DOCUMENT_FRAGMENT", jsGlobal.wrap(1024.0))
            setHidden("SHOW_NOTATION", jsGlobal.wrap(2048.0))
            setHidden("FILTER_ACCEPT", jsGlobal.wrap(1.0))
            setHidden("FILTER_REJECT", jsGlobal.wrap(2.0))
            setHidden("FILTER_SKIP", jsGlobal.wrap(3.0))
        }
        jsGlobal.setHidden("NodeFilter", nodeFilterObj)
    }

    fun clearCache() {
        domToJs.clear()
        jsToDom.clear()
        outputDefaultValues.clear()
        outputValueDirtied.clear()
        dialogReturnValues.clear()
        explicitEventHandlers.clear()
        compiledAttrEventHandlers.clear()
        docDesignMode.clear()
        engine.cssResolver.clearDesignMode()
    }

    internal fun findWrappedNode(node: WebDomNode): GenericObject? = domToJs[node]

    internal fun bindCustomElementWrapper(el: WebDomElement, js: GenericObject) {
        domToJs[el] = js
        jsToDom[js] = el
        attachCommonNodeApis(el, js)
        events.attachEventTargetMethods(el, js)
        attachElementApis(el, js)
    }

    fun registerHtmlTagConstructor(lowerTagName: String, constructor: BaseFunction) {
        val clean = lowerTagName.trim().lowercase()
        if (clean.isNotEmpty()) {
            registeredTagConstructors[clean] = constructor
        }
    }

    fun registerElementBindHook(
        lowerTagName: String,
        hook: (element: WebDomElement, wrapper: GenericObject) -> Unit
    ) {
        val clean = lowerTagName.trim().lowercase()
        if (clean.isNotEmpty()) {
            elementBindHooks.getOrPut(clean) { ArrayList() }.add(hook)
        }
    }

    internal fun ensureElementWrapperWithoutUpgrade(
        el: WebDomElement,
        overrideCtor: BaseFunction? = null
    ): GenericObject {
        domToJs[el]?.let { return it }
        val ctor = overrideCtor
            ?: registeredTagConstructors[el.lowerTagName]
            ?: if (el.namespaceURI == WebDomElement.SVG_NAMESPACE) {
                if (el.lowerTagName == "svg") {
                    jsGlobal.get("SVGSVGElement", Scopable.OR_NULL) as? BaseFunction
                } else {
                    jsGlobal.get("SVGElement", Scopable.OR_NULL) as? BaseFunction
                }
            } else {
                htmlTagConstructors[el.lowerTagName]
                    ?: if (el.lowerTagName in STANDARD_HTML_TAGS || '-' in el.lowerTagName) {
                        jsGlobal.get("HTMLElement", Scopable.OR_NULL) as? BaseFunction
                    } else {
                        jsGlobal.get("HTMLUnknownElement", Scopable.OR_NULL) as? BaseFunction
                    }
            }
            ?: (jsGlobal.get("HTMLElement", Scopable.OR_NULL) as? BaseFunction)
        val js = GenericObject(ctor, jsGlobal)
        bindCustomElementWrapper(el, js)
        return js
    }

    fun wrapElement(element: WebDomElement): GenericObject = wrapNode(element)

    fun unwrapNode(jsObj: BaseObject?): WebDomNode? =
        if (jsObj == null) null else jsToDom[jsObj]

    fun unwrapElement(jsObj: BaseObject?): WebDomElement? =
        unwrapNode(jsObj) as? WebDomElement

    fun wrapNodeOrNull(node: WebDomNode?): BaseObject =
        if (node == null) Null else wrapNode(node)

    private fun isInsideInertTemplateContent(node: WebDomNode): Boolean {
        var cur: WebDomNode? = node
        while (cur != null) {
            if (cur is WebDomDocumentFragment && cur.isInertTemplateContent) return true
            cur = cur.parentNode
        }
        return false
    }

    fun wrapNode(node: WebDomNode): GenericObject {
        domToJs[node]?.let { return it }

        if (node is WebDomElement) {
            val doc = node.ownerDocument
            val canUpgrade = doc === engine.document && !doc.isInertTemplateDocument && !isInsideInertTemplateContent(node)
            val ce = if (canUpgrade) customElementsRegistry else null
            val customCtor = ce?.getConstructorForTag(node.lowerTagName)
            val js = ensureElementWrapperWithoutUpgrade(node, customCtor)
            if (ce != null && !ce.isUpgradedOrUpgrading(node)) {
                ce.upgradeElementIfNeeded(node, js)
            }
            return js
        }

        val ctor = when (node) {
            is WebDomShadowRoot -> jsGlobal.get("ShadowRoot", Scopable.OR_NULL) as? BaseFunction
            is WebDomDocumentFragment -> jsGlobal.get("DocumentFragment", Scopable.OR_NULL) as? BaseFunction
            is WebDomDocument -> jsGlobal.get("Document", Scopable.OR_NULL) as? BaseFunction
            else -> jsGlobal.get("Node", Scopable.OR_NULL) as? BaseFunction
        }

        val js = GenericObject(ctor, jsGlobal)
        domToJs[node] = js
        jsToDom[js] = node

        attachCommonNodeApis(node, js)
        events.attachEventTargetMethods(node, js)

        when (node) {
            is WebDomDocument -> attachDocumentApis(node, js)
            is WebDomDocumentType -> {
                js.setHidden("name", jsGlobal.wrap(node.name))
                js.setHidden("publicId", jsGlobal.wrap(node.publicId))
                js.setHidden("systemId", jsGlobal.wrap(node.systemId))
            }
            is WebDomShadowRoot -> attachShadowRootApis(node, js)
            is WebDomDocumentFragment -> attachFragmentApis(node, js)
            is WebDomText, is WebDomComment -> attachCharacterDataApis(node, js)
        }
        return js
    }

    fun wrapElementList(elements: List<WebDomNode>): GenericArray =
        GenericArray(jsGlobal, jsGlobal.Array, elements.map { wrapNode(it) as BaseObject? }.toTypedArray()).also { listObj ->
            listObj.setHidden("item", fn("item") { _this, params ->
                val idx = params.getOrNull(0)?.toInt() ?: -1
                if (idx in 0 until _this.get("length").toInt()) _this.get(idx) else Null
            })
        }

    private fun attachCommonNodeApis(node: WebDomNode, js: GenericObject) {
        // W3C Node, ParentNode, and NonDocumentTypeChildNode accessors are installed as configurable
        // prototype accessors on Node.prototype, Element.prototype, DocumentFragment.prototype, and
        // Document.prototype so ShadyDOM / Polymer / custom element subclasses see native descriptors
        // and are never shadowed by instance properties.
        @Suppress("UNUSED_VARIABLE")
        val unusedNode = node
        @Suppress("UNUSED_VARIABLE")
        val unusedJs = js
    }

    private fun attachCharacterDataApis(node: WebDomNode, js: GenericObject) {
        js.defineProperty("data", fn("get_data") { _, _ ->
            jsGlobal.wrap(when (node) {
                is WebDomText -> node.data
                is WebDomComment -> node.data
                else -> ""
            })
        }, fn("set_data") { _, p ->
            val s = p.getOrNull(0)?.toString().orEmpty()
            node.textContent = s
            Undefined
        })
        js.defineProperty("length", fn("get_length") { _, _ ->
            jsGlobal.wrap(node.textContent.length.toDouble())
        }, jsGlobal.NOOP)
        if (node is WebDomText) {
            js.setHidden("splitText", fn("splitText") { _, p ->
                wrapNode(node.splitText(p.getOrNull(0)?.toInt() ?: 0))
            })
        }
    }

    private fun attachFragmentApis(frag: WebDomDocumentFragment, js: GenericObject) {
        // Inherited from DocumentFragment.prototype (installed in installFragmentPrototypeMethods)
        @Suppress("UNUSED_VARIABLE")
        val unusedFrag = frag
        @Suppress("UNUSED_VARIABLE")
        val unusedJs = js
    }

    private fun attachShadowRootApis(sr: WebDomShadowRoot, js: GenericObject) {
        attachFragmentApis(sr, js)
        js.setHidden("mode", jsGlobal.wrap(sr.mode))
        js.setHidden("delegatesFocus", jsGlobal.wrap(sr.delegatesFocus))
        js.defineProperty("host", fn("get_host") { _, _ -> wrapNode(sr.host) }, jsGlobal.NOOP)
        js.defineProperty("innerHTML", fn("get_innerHTML") { _, _ -> jsGlobal.wrap(sr.innerHTML) },
            fn("set_innerHTML") { _, p -> sr.innerHTML = p.getOrNull(0)?.toString().orEmpty(); Undefined })
        shadowCssomBindHook?.invoke(sr, js)
    }

    private fun attachDocumentApis(doc: WebDomDocument, js: GenericObject) {
        js.defineProperty("defaultView", fn("get_defaultView") { _, _ ->
            if (doc === engine.document) windowObject else Null
        }, jsGlobal.NOOP)
        js.defineProperty("designMode", fn("get_designMode") { _, _ ->
            jsGlobal.wrap(docDesignMode[doc] ?: "off")
        }, fn("set_designMode") { _, p ->
            val v = p.getOrNull(0)?.toString()?.lowercase()
            if (v == "on" || v == "off") {
                docDesignMode[doc] = v
                engine.cssResolver.setDocumentDesignMode(doc, v == "on")
                doc.notifyDomChanged()
            }
            Undefined
        })
        js.defineProperty("doctype", fn("get_doctype") { _, _ -> wrapNodeOrNull(doc.doctype) }, jsGlobal.NOOP)
        js.defineProperty("documentElement", fn("get_documentElement") { _, _ -> wrapNodeOrNull(doc.documentElement) }, jsGlobal.NOOP)
        js.defineProperty("head", fn("get_head") { _, _ -> wrapNodeOrNull(doc.head) }, jsGlobal.NOOP)
        js.defineProperty("body", fn("get_body") { _, _ -> wrapNodeOrNull(doc.body) }, jsGlobal.NOOP)
        js.defineProperty("scrollingElement", fn("get_scrollingElement") { _, _ -> wrapNodeOrNull(doc.scrollingElement) }, jsGlobal.NOOP)
        js.defineProperty("activeElement", fn("get_activeElement") { _, _ ->
            wrapNodeOrNull(doc.activeElement ?: doc.body)
        }, jsGlobal.NOOP)
        js.defineProperty("readyState", fn("get_readyState") { _, _ -> jsGlobal.wrap(doc.readyState) }, jsGlobal.NOOP)
        js.defineProperty("title", fn("get_title") { _, _ -> jsGlobal.wrap(doc.title) },
            fn("set_title") { _, p -> doc.title = p.getOrNull(0)?.toString().orEmpty(); Undefined })
        js.defineProperty("URL", fn("get_URL") { _, _ -> jsGlobal.wrap(doc.url) }, jsGlobal.NOOP)
        js.defineProperty("documentURI", fn("get_documentURI") { _, _ -> jsGlobal.wrap(doc.url) }, jsGlobal.NOOP)
        js.defineProperty("location", fn("get_location") { _, _ ->
            locationObject ?: Null
        }, fn("set_location") { _, p ->
            val loc = locationObject
            val href = p.getOrNull(0)?.toString().orEmpty()
            if (loc != null) loc.set("href", jsGlobal.wrap(href))
            Undefined
        })
        js.defineProperty("baseURI", fn("get_baseURI") { _, _ -> jsGlobal.wrap(engine.resolveDocumentBaseUrl(doc.url)) }, jsGlobal.NOOP)
        js.defineProperty("currentScript", fn("get_currentScript") { _, _ -> wrapNodeOrNull(doc.currentScript) }, jsGlobal.NOOP)
        js.defineProperty("scripts", fn("get_scripts") { _, _ ->
            wrapElementList(doc.getElementsByTagName("script"))
        }, jsGlobal.NOOP)
        js.defineProperty("images", fn("get_images") { _, _ ->
            wrapElementList(doc.getElementsByTagName("img"))
        }, jsGlobal.NOOP)
        js.defineProperty("forms", fn("get_forms") { _, _ ->
            wrapElementList(doc.getElementsByTagName("form"))
        }, jsGlobal.NOOP)
        js.defineProperty("links", fn("get_links") { _, _ ->
            val matched = doc.getElementsByTagName("*").filter { el ->
                (el.lowerTagName == "a" || el.lowerTagName == "area") && el.hasAttribute("href")
            }
            wrapElementList(matched)
        }, jsGlobal.NOOP)
        js.defineProperty("domain", fn("get_domain") { _, _ -> jsGlobal.wrap(doc.getDomain()) }, jsGlobal.NOOP)
        js.defineProperty("referrer", fn("get_referrer") { _, _ -> jsGlobal.wrap(documentReferrer) }, jsGlobal.NOOP)
        js.defineProperty("characterSet", fn("get_charset") { _, _ -> jsGlobal.wrap(doc.characterSet) }, jsGlobal.NOOP)
        js.defineProperty("charset", fn("get_charsetAlias") { _, _ -> jsGlobal.wrap(doc.characterSet) }, jsGlobal.NOOP)
        js.defineProperty("inputEncoding", fn("get_inputEncoding") { _, _ -> jsGlobal.wrap(doc.characterSet) }, jsGlobal.NOOP)
        js.defineProperty("contentType", fn("get_contentType") { _, _ -> jsGlobal.wrap("text/html") }, jsGlobal.NOOP)
        js.defineProperty("dir", fn("get_dir") { _, _ ->
            jsGlobal.wrap(doc.documentElement?.getAttribute("dir").orEmpty())
        }, fn("set_dir") { _, p ->
            doc.documentElement?.setAttribute("dir", p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty())
            Undefined
        })
        js.defineProperty("compatMode", fn("get_compatMode") { _, _ -> jsGlobal.wrap(doc.compatMode) }, jsGlobal.NOOP)
        js.defineProperty("hidden", fn("get_hidden") { _, _ -> jsGlobal.wrap(doc.hidden) }, jsGlobal.NOOP)
        js.defineProperty("visibilityState", fn("get_visibilityState") { _, _ -> jsGlobal.wrap(doc.visibilityState) }, jsGlobal.NOOP)
        js.defineProperty("cookie", fn("get_cookie") { _, _ -> jsGlobal.wrap(doc.cookieString) },
            fn("set_cookie") { _, p -> doc.cookieString = p.getOrNull(0)?.toString().orEmpty(); Undefined })

        val allCollection = GenericObject(jsGlobal).apply {
            defineProperty("length", fn("get_length") { _, _ ->
                jsGlobal.wrap(doc.getElementsByTagName("*").size.toDouble())
            }, jsGlobal.NOOP)
            setHidden("item", fn("item") { _, p ->
                val idx = p.getOrNull(0)?.toInt() ?: -1
                val list = doc.getElementsByTagName("*")
                if (idx in list.indices) wrapNode(list[idx]) else Null
            })
            setHidden("namedItem", fn("namedItem") { _, p ->
                val name = p.getOrNull(0)?.toString().orEmpty()
                if (name.isEmpty()) Null else {
                    val match = doc.getElementById(name)
                        ?: doc.getElementsByTagName("*").firstOrNull { it.getAttribute("name") == name }
                    wrapNodeOrNull(match)
                }
            })
        }
        js.setHidden("all", allCollection)

        val timelineObj = GenericObject(jsGlobal).apply {
            defineConfigurableAccessor(this, "currentTime", fn("get_currentTime") { _, _ ->
                val perf = jsGlobal.get("performance", Scopable.OR_NULL)
                val nowFn = perf?.get("now", Scopable.OR_NULL) as? BaseFunction
                if (perf != null && nowFn != null) nowFn.call(perf) else jsGlobal.wrap(0.0)
            })
        }
        js.defineProperty("timeline", fn("get_timeline") { _, _ ->
            documentTimelineProvider?.invoke() ?: timelineObj
        }, jsGlobal.NOOP)
        js.setHidden("getAnimations", fn("getAnimations") { _, _ ->
            documentGetAnimationsHandler?.invoke() ?: GenericArray(jsGlobal)
        })

        js.setHidden("createElement", fn("createElement") { _, p ->
            wrapNode(doc.createElement(p.getOrNull(0)?.toString().orEmpty()))
        })
        js.setHidden("createElementNS", fn("createElementNS") { _, p ->
            val ns = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString()
            val qName = p.getOrNull(1)?.toString().orEmpty()
            wrapNode(doc.createElementNS(ns, qName))
        })
        js.setHidden("createTextNode", fn("createTextNode") { _, p ->
            wrapNode(doc.createTextNode(p.getOrNull(0)?.toString().orEmpty()))
        })
        js.setHidden("createComment", fn("createComment") { _, p ->
            wrapNode(doc.createComment(p.getOrNull(0)?.toString().orEmpty()))
        })
        js.setHidden("createDocumentFragment", fn("createDocumentFragment") { _, _ ->
            wrapNode(doc.createDocumentFragment())
        })
        js.setHidden("createEvent", fn("createEvent") { _, p ->
            events.createLegacyEvent(p.getOrNull(0)?.toString().orEmpty())
        })
        js.setHidden("createTreeWalker", fn("createTreeWalker") { _, p ->
            createDomWalker(
                root = requireDomNode(p.getOrNull(0)),
                whatToShow = p.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: -1,
                filter = p.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }
            )
        })
        js.setHidden("createNodeIterator", fn("createNodeIterator") { _, p ->
            createDomWalker(
                root = requireDomNode(p.getOrNull(0)),
                whatToShow = p.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: -1,
                filter = p.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }
            )
        })
        js.setHidden("importNode", fn("importNode") { _, p ->
            val n = requireDomNode(p.getOrNull(0))
            val deep = p.getOrNull(1)?.toBool() ?: false
            val imported = doc.importNode(n, deep)
            if (doc === engine.document) {
                customElementsRegistry?.upgradeAnyDefinedSubtree(imported)
            }
            wrapNode(imported)
        })
        js.setHidden("adoptNode", fn("adoptNode") { _, p ->
            val n = requireDomNode(p.getOrNull(0))
            val adopted = doc.adoptNode(n)
            if (doc === engine.document) {
                customElementsRegistry?.upgradeAnyDefinedSubtree(adopted)
            }
            wrapNode(adopted)
        })
        js.setHidden("getElementById", fn("getElementById") { _, p ->
            wrapNodeOrNull(doc.getElementById(p.getOrNull(0)?.toString().orEmpty()))
        })
        js.setHidden("getElementsByTagName", fn("getElementsByTagName") { _, p ->
            wrapElementList(doc.getElementsByTagName(p.getOrNull(0)?.toString().orEmpty()))
        })
        js.setHidden("getElementsByClassName", fn("getElementsByClassName") { _, p ->
            wrapElementList(doc.getElementsByClassName(p.getOrNull(0)?.toString().orEmpty()))
        })
        js.setHidden("getElementsByName", fn("getElementsByName") { _, p ->
            wrapElementList(doc.getElementsByName(p.getOrNull(0)?.toString().orEmpty()))
        })
        js.setHidden("querySelector", fn("querySelector") { _, p ->
            wrapNodeOrNull(doc.querySelector(p.getOrNull(0)?.toString().orEmpty()))
        })
        js.setHidden("querySelectorAll", fn("querySelectorAll") { _, p ->
            wrapElementList(doc.querySelectorAll(p.getOrNull(0)?.toString().orEmpty()))
        })
        js.setHidden("elementFromPoint", fn("elementFromPoint") { _, p ->
            val x = p.getOrNull(0)?.toDouble() ?: 0.0
            val y = p.getOrNull(1)?.toDouble() ?: 0.0
            wrapNodeOrNull(doc.elementFromPoint(x, y))
        })
        js.setHidden("elementsFromPoint", fn("elementsFromPoint") { _, p ->
            val x = p.getOrNull(0)?.toDouble() ?: 0.0
            val y = p.getOrNull(1)?.toDouble() ?: 0.0
            wrapElementList(doc.elementsFromPoint(x, y))
        })

        val implObj = GenericObject(jsGlobal).apply {
            setHidden("createHTMLDocument", fn("createHTMLDocument") { _, p ->
                val newDoc = WebDomDocument(doc.url, doc.allowStorage)
                WebDomHtmlParser.toWebDomDocument(
                    DomHandler.parseDocument("<!DOCTYPE html><html><head><title></title></head><body></body></html>", WebDomHtmlParser.HTML_OPTIONS),
                    newDoc
                )
                p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()?.let { newDoc.title = it }
                wrapNode(newDoc)
            })
        }
        js.setHidden("implementation", implObj)
        documentCssomBindHook?.invoke(doc, js)
        documentFontsBindHook?.invoke(doc, js)
    }

    private fun createDomWalker(
        root: WebDomNode,
        whatToShow: Int,
        filter: BaseObject?
    ): GenericObject {
        fun collectMatches(): List<WebDomNode> {
            val out = ArrayList<WebDomNode>()
            fun accepts(n: WebDomNode): Boolean {
                val bit = when (n.nodeType) {
                    1 -> 1       // ELEMENT_NODE
                    3 -> 4       // TEXT_NODE
                    8 -> 128     // COMMENT_NODE
                    9 -> 256     // DOCUMENT_NODE
                    10 -> 512    // DOCUMENT_TYPE_NODE
                    11 -> 1024   // DOCUMENT_FRAGMENT_NODE
                    else -> 1
                }
                if ((whatToShow and bit) == 0) return false
                if (filter != null) {
                    val fnObj = (filter as? BaseFunction)
                        ?: (filter.get("acceptNode", Scopable.OR_NULL) as? BaseFunction)
                    if (fnObj != null) {
                        val res = fnObj.call(filter, wrapNode(n)).toInt()
                        if (res != 1) return false
                    }
                }
                return true
            }
            fun walk(n: WebDomNode) {
                if (accepts(n)) out.add(n)
                for (c in n.childNodes) walk(c)
            }
            walk(root)
            return out
        }
        var currentNodeRef: WebDomNode = root
        return GenericObject(jsGlobal).apply {
            setHidden("root", wrapNode(root))
            setHidden("whatToShow", jsGlobal.wrap(whatToShow.toDouble()))
            setHidden("filter", filter ?: Null)
            defineProperty(
                "currentNode",
                fn("get_currentNode") { _, _ -> wrapNode(currentNodeRef) },
                fn("set_currentNode") { _, p ->
                    val next = unwrapNode(p.getOrNull(0))
                    if (next != null) currentNodeRef = next
                    Undefined
                }
            )
            setHidden("nextNode", fn("nextNode") { _, _ ->
                val list = collectMatches()
                val idx = list.indexOfFirst { it === currentNodeRef }
                val next = if (idx >= 0) list.getOrNull(idx + 1) else list.firstOrNull { it !== root }
                if (next != null) {
                    currentNodeRef = next
                    wrapNode(next)
                } else Null
            })
            setHidden("previousNode", fn("previousNode") { _, _ ->
                val list = collectMatches()
                val idx = list.indexOfFirst { it === currentNodeRef }
                val prev = if (idx > 0) list[idx - 1] else null
                if (prev != null) {
                    currentNodeRef = prev
                    wrapNode(prev)
                } else Null
            })
            setHidden("firstChild", fn("firstChild") { _, _ ->
                val c = currentNodeRef.childNodes.firstOrNull()
                if (c != null) { currentNodeRef = c; wrapNode(c) } else Null
            })
            setHidden("lastChild", fn("lastChild") { _, _ ->
                val c = currentNodeRef.childNodes.lastOrNull()
                if (c != null) { currentNodeRef = c; wrapNode(c) } else Null
            })
            setHidden("parentNode", fn("parentNode") { _, _ ->
                val p = currentNodeRef.parentNode
                if (p != null && currentNodeRef !== root) { currentNodeRef = p; wrapNode(p) } else Null
            })
            setHidden("nextSibling", fn("nextSibling") { _, _ ->
                val s = currentNodeRef.nextSibling
                if (s != null) { currentNodeRef = s; wrapNode(s) } else Null
            })
            setHidden("previousSibling", fn("previousSibling") { _, _ ->
                val s = currentNodeRef.previousSibling
                if (s != null) { currentNodeRef = s; wrapNode(s) } else Null
            })
        }
    }

    private fun attachElementApis(el: WebDomElement, js: GenericObject) {
        // W3C Element/HTMLElement properties (tagName, localName, namespaceURI, id, className,
        // innerHTML, outerHTML, hidden, shadowRoot) live on Element.prototype / HTMLElement.prototype
        // so subclass prototypes (e.g. Polymer/PolySi custom elements) are never shadowed.

        // NamedNodeMap-like live attributes object
        val attrsProxy = object : GenericObject(jsGlobal) {
            init {
                setHidden("item", fn("item") { _, p ->
                    val idx = p.getOrNull(0)?.toInt() ?: -1
                    val entry = if (idx >= 0) el.attributesMap.entries.elementAtOrNull(idx) else null
                    if (entry != null) attrNodeWrapper(el, entry.key, entry.value) else Null
                })
                setHidden("getNamedItem", fn("getNamedItem") { _, p ->
                    val name = p.getOrNull(0)?.toString()?.lowercase().orEmpty()
                    val v = el.attributesMap[name]
                    if (v != null) attrNodeWrapper(el, name, v) else Null
                })
                setHidden("removeNamedItem", fn("removeNamedItem") { _, p ->
                    val name = p.getOrNull(0)?.toString()?.lowercase().orEmpty()
                    val v = el.attributesMap[name]
                    if (v != null) {
                        el.removeAttribute(name)
                        attrNodeWrapper(null, name, v)
                    } else Null
                })
                set(jsGlobal.Symbol.iteratorSymbol, object : AbstractFunction(jsGlobal) {
                    override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                        val snapshot = el.attributesMap.entries.map { attrNodeWrapper(el, it.key, it.value) }
                        var cursor = 0
                        val iter = GenericObject(jsGlobal)
                        iter.setHidden("next", fn("next") { _, _ ->
                            val step = GenericObject(jsGlobal)
                            if (cursor < snapshot.size) {
                                step.set("done", jsGlobal.Boolean.FALSE)
                                step.set("value", snapshot[cursor++])
                            } else {
                                step.set("done", jsGlobal.Boolean.TRUE)
                                step.set("value", Undefined)
                            }
                            step
                        })
                        return iter
                    }
                })
            }
            override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                if (key == "length") return jsGlobal.wrap(el.attributesMap.size.toDouble())
                val idx = key.toIntOrNull()
                if (idx != null) {
                    val entry = el.attributesMap.entries.elementAtOrNull(idx) ?: return Null
                    return attrNodeWrapper(el, entry.key, entry.value)
                }
                el.attributesMap[key.lowercase()]?.let { return attrNodeWrapper(el, key.lowercase(), it) }
                return super.get(key, _this, or)
            }
            override fun get(index: Int, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                val entry = el.attributesMap.entries.elementAtOrNull(index) ?: return Null
                return attrNodeWrapper(el, entry.key, entry.value)
            }
        }
        js.setHidden("attributes", attrsProxy)

        // classList (DOMTokenList)
        js.setHidden("classList", buildClassListObject(el))
        // dataset (DOMStringMap)
        js.setHidden("dataset", buildDatasetObject(el))
        // style (CSSStyleDeclaration)
        js.setHidden("style", buildInlineStyleObject(el))

        if (el.lowerTagName == "slot") {
            js.setHidden("assignedNodes", fn("assignedNodes") { _, p ->
                val flatten = (p.getOrNull(0) as? GenericObject)?.get("flatten", Scopable.OR_NULL)?.toBool() ?: false
                val sr = el.getRootNode(false) as? WebDomShadowRoot
                val nodes = sr?.assignedNodesForSlot(el, flatten).orEmpty()
                wrapElementList(nodes)
            })
            js.setHidden("assignedElements", fn("assignedElements") { _, p ->
                val flatten = (p.getOrNull(0) as? GenericObject)?.get("flatten", Scopable.OR_NULL)?.toBool() ?: false
                val sr = el.getRootNode(false) as? WebDomShadowRoot
                val nodes = sr?.assignedNodesForSlot(el, flatten).orEmpty().filterIsInstance<WebDomElement>()
                wrapElementList(nodes)
            })
        }

        // <template>
        if (el.isTemplateTag) {
            js.defineProperty("content", fn("get_content") { _, _ -> wrapNode(el.templateContent) }, jsGlobal.NOOP)
        }

        // Geometry & Box properties
        geometryBindHook?.invoke(el, js)

        // Specialized element APIs
        when (el.lowerTagName) {
            "form" -> attachFormApis(el, js)
            "input", "textarea", "select", "option", "button" -> attachFormControlApis(el, js)
            "fieldset" -> attachFieldSetApis(el, js)
            "datalist" -> attachDataListApis(el, js)
            "output" -> attachOutputApis(el, js)
            "progress" -> attachProgressApis(el, js)
            "meter" -> attachMeterApis(el, js)
            "label" -> attachLabelApis(el, js)
            "ol" -> attachOListApis(el, js)
            "details" -> defineBoolAttrProp(el, js, "open")
            "dialog" -> attachDialogApis(el, js)
            "time" -> defineStringAttrProp(el, js, "dateTime", "datetime")
            "data" -> defineStringAttrProp(el, js, "value")
            "table", "thead", "tbody", "tfoot", "tr", "td", "th" -> attachTableApis(el, js)
            "canvas" -> attachCanvasApis(el, js)
            "img" -> imageBindHook?.invoke(el, js)
            "iframe" -> {
                attachIframeApis(el, js)
                iframeBindHook?.invoke(el, js)
            }
            "a", "area" -> {
                anchorBindHook?.invoke(el, js)
                attachAnchorRelAndPingApis(el, js)
            }
            "script" -> attachScriptApis(el, js)
            "link" -> attachLinkApis(el, js)
            "base" -> attachBaseApis(el, js)
            "style" -> attachStyleElementApis(el, js)
        }
        elementBindHooks[el.lowerTagName]?.forEach { hook ->
            hook(el, js)
        }
    }

    private fun resolveElementUrlAttr(el: WebDomElement, attrName: String): String {
        val raw = el.getAttribute(attrName) ?: return ""
        val baseUrl = engine.resolveDocumentBaseUrl(el.ownerDocument?.url ?: engine.document.url)
        return engine.resourceLoader.resolveUrl(raw, baseUrl)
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

    private fun attachScriptApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("src", fn("get_src") { _, _ ->
            jsGlobal.wrap(resolveElementUrlAttr(el, "src"))
        }, fn("set_src") { _, p ->
            val v = p.getOrNull(0)
            if (v == null || v === Null || v === Undefined) el.removeAttribute("src")
            else el.setAttribute("src", v.toString())
            Undefined
        })
        defineStringAttrProp(el, js, "type")
        defineStringAttrProp(el, js, "charset")
        defineStringAttrProp(el, js, "crossOrigin", "crossorigin")
        defineStringAttrProp(el, js, "integrity")
        defineStringAttrProp(el, js, "referrerPolicy", "referrerpolicy")
        defineBoolAttrProp(el, js, "async")
        defineBoolAttrProp(el, js, "defer")
        defineBoolAttrProp(el, js, "noModule", "nomodule")
        js.defineProperty("text", fn("get_text") { _, _ ->
            jsGlobal.wrap(el.textContent)
        }, fn("set_text") { _, p ->
            el.textContent = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            Undefined
        })
    }

    private fun attachLinkApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("href", fn("get_href") { _, _ ->
            jsGlobal.wrap(resolveElementUrlAttr(el, "href"))
        }, fn("set_href") { _, p ->
            val v = p.getOrNull(0)
            if (v == null || v === Null || v === Undefined) el.removeAttribute("href")
            else el.setAttribute("href", v.toString())
            Undefined
        })
        defineStringAttrProp(el, js, "rel")
        js.setHidden("relList", buildTokenListForAttribute(el, "rel", SUPPORTED_LINK_REL_TOKENS))
        defineStringAttrProp(el, js, "as")
        defineStringAttrProp(el, js, "type")
        defineStringAttrProp(el, js, "media")
        defineStringAttrProp(el, js, "hreflang")
        defineStringAttrProp(el, js, "crossOrigin", "crossorigin")
        defineStringAttrProp(el, js, "integrity")
        defineBoolAttrProp(el, js, "disabled")
        js.defineProperty("sheet", fn("get_sheet") { _, _ ->
            engine.ensureStylesheetsSynced()
            val model = el.ownerDocument?.styleSheets?.firstOrNull { it.ownerNode === el }
            if (model != null) {
                val docJs = el.ownerDocument?.let { domToJs[it] }
                val sheets = docJs?.get("styleSheets", Scopable.OR_NULL)
                val len = sheets?.get("length")?.toInt() ?: 0
                for (i in 0 until len) {
                    val s = sheets?.get(i)
                    if (s?.get("ownerNode", Scopable.OR_NULL) === js) return@fn s
                }
            }
            Null
        }, fn("set_sheet") { _, _ -> Undefined })
        linkBindHook?.invoke(el, js)
    }

    private fun attachBaseApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("href", fn("get_href") { _, _ ->
            val raw = el.getAttribute("href")
            if (raw == null) jsGlobal.wrap(engine.document.url)
            else jsGlobal.wrap(engine.resourceLoader.resolveUrl(raw, engine.document.url))
        }, fn("set_href") { _, p ->
            val v = p.getOrNull(0)
            if (v == null || v === Null || v === Undefined) el.removeAttribute("href")
            else el.setAttribute("href", v.toString())
            Undefined
        })
        defineStringAttrProp(el, js, "target")
    }

    private fun attachStyleElementApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("sheet", fn("get_sheet") { _, _ ->
            engine.ensureStylesheetsSynced()
            val model = el.ownerDocument?.styleSheets?.firstOrNull { it.ownerNode === el }
            if (model != null) {
                // Delegate via document styleSheet cache if bound
                val docJs = el.ownerDocument?.let { domToJs[it] }
                val sheets = docJs?.get("styleSheets", Scopable.OR_NULL)
                val len = sheets?.get("length")?.toInt() ?: 0
                for (i in 0 until len) {
                    val s = sheets?.get(i)
                    if (s?.get("ownerNode", Scopable.OR_NULL) === js) return@fn s
                }
            }
            Null
        }, jsGlobal.NOOP)
    }

    private fun attachCanvasApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("width", fn("get_width") { _, _ ->
            jsGlobal.wrap((el.getAttribute("width")?.toIntOrNull() ?: 300).toDouble())
        }, fn("set_width") { _, p ->
            el.setAttribute("width", (p.getOrNull(0)?.toInt() ?: 300).coerceAtLeast(1).toString())
            Undefined
        })
        js.defineProperty("height", fn("get_height") { _, _ ->
            jsGlobal.wrap((el.getAttribute("height")?.toIntOrNull() ?: 150).toDouble())
        }, fn("set_height") { _, p ->
            el.setAttribute("height", (p.getOrNull(0)?.toInt() ?: 150).coerceAtLeast(1).toString())
            Undefined
        })
        js.setHidden("getContext", fn("getContext") { _, p ->
            val kind = p.getOrNull(0)?.toString()?.lowercase().orEmpty()
            val attrs = p.getOrNull(1)
            canvasContextFactory?.invoke(el, kind, attrs) ?: Null
        })
        js.setHidden("toDataURL", fn("toDataURL") { _, p ->
            val mime = p.getOrNull(0)?.takeIf { it !== Undefined }?.toString() ?: "image/png"
            val q = p.getOrNull(1)?.takeIf { it !== Undefined }?.toDouble()?.toFloat() ?: 0.92f
            jsGlobal.wrap(engine.canvasToDataUrl(el, mime, q))
        })
        js.setHidden("toBlob", fn("toBlob") { _, p ->
            val cb = p.getOrNull(0) as? BaseFunction
            val mime = p.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "image/png"
            val q = p.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }?.toDouble()?.toFloat() ?: 0.92f
            val (encoded, actualMime) = engine.encodeCanvasBytes(el, mime, q)
            val rawUint8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? com.nexustools.njs.runtime.Uint8Array
            val u8 = com.nexustools.njs.runtime.Uint8Array.Instance(jsGlobal, rawUint8Ctor, encoded)
            val blobCtor = jsGlobal.get("Blob", Scopable.OR_NULL) as? BaseFunction
            val blob = if (blobCtor != null) {
                val parts = GenericArray(jsGlobal, jsGlobal.Array, arrayOf(u8))
                val opts = GenericObject(jsGlobal).apply { set("type", jsGlobal.wrap(actualMime)) }
                blobCtor.construct(parts, opts)
            } else {
                Null
            }
            cb?.call(Undefined, blob)
            Undefined
        })
        js.setHidden("transferControlToOffscreen", fn("transferControlToOffscreen") { _, _ ->
            canvasTransferOffscreenHandler?.invoke(el)
                ?: throw JSError.JavaException("NotSupportedError", "OffscreenCanvas transferControlToOffscreen unavailable")
        })
    }

    private fun attachFormApis(formEl: WebDomElement, js: GenericObject) {
        js.defineProperty("elements", fn("get_elements") { _, _ ->
            wrapElementList(collectFormListedElements(formEl))
        }, jsGlobal.NOOP)
        js.setHidden("checkValidity", fn("checkValidity") { _, _ ->
            var allOk = true
            fun walk(n: WebDomNode) {
                for (c in n.childNodes) {
                    if (c is WebDomElement) {
                        if (c.willValidate() && !c.isValidityValid()) {
                            events.dispatchSimpleEvent(c, "invalid", bubbles = false, cancelable = true)
                            allOk = false
                        }
                        walk(c)
                    }
                }
            }
            walk(formEl)
            jsGlobal.wrap(allOk)
        })
        js.setHidden("reportValidity", js.get("checkValidity"))
        js.setHidden("submit", fn("submit") { _, _ ->
            events.dispatchSimpleEvent(formEl, "submit", bubbles = true, cancelable = true)
            Undefined
        })
        js.setHidden("reset", fn("reset") { _, _ ->
            val allowed = events.dispatchSimpleEvent(formEl, "reset", bubbles = true, cancelable = true)
            if (allowed) {
                fun walk(n: WebDomNode) {
                    for (c in n.childNodes) {
                        if (c is WebDomElement) {
                            if (c.lowerTagName in setOf("input", "select", "textarea")) c.resetFormControl()
                            else if (c.lowerTagName == "output") events.onResetElement?.invoke(c)
                            walk(c)
                        }
                    }
                }
                walk(formEl)
            }
            Undefined
        })
    }

    private fun collectFormListedElements(root: WebDomElement): List<WebDomElement> {
        val list = ArrayList<WebDomElement>()
        fun walk(n: WebDomNode) {
            for (c in n.childNodes) {
                if (c is WebDomElement) {
                    if (c.lowerTagName in setOf("input", "select", "textarea", "button", "fieldset", "output")) {
                        list.add(c)
                    }
                    walk(c)
                }
            }
        }
        walk(root)
        return list
    }

    private fun attachFieldSetApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("elements", fn("get_elements") { _, _ ->
            wrapElementList(collectFormListedElements(el))
        }, jsGlobal.NOOP)
        defineBoolAttrProp(el, js, "disabled")
        defineStringAttrProp(el, js, "name")
        js.defineProperty("form", fn("get_form") { _, _ -> wrapNodeOrNull(el.findOwningForm()) }, jsGlobal.NOOP)
        js.defineProperty("labels", fn("get_labels") { _, _ -> wrapElementList(findLabelsForControl(el)) }, jsGlobal.NOOP)
        js.defineProperty("type", fn("get_type") { _, _ -> jsGlobal.wrap("fieldset") }, jsGlobal.NOOP)
    }

    private fun attachDataListApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("options", fn("get_options") { _, _ -> wrapElementList(el.collectOptions()) }, jsGlobal.NOOP)
    }

    private fun attachOutputApis(el: WebDomElement, js: GenericObject) {
        if (el !in outputDefaultValues) {
            outputDefaultValues[el] = el.textContent
        }
        js.setHidden("htmlFor", buildTokenListForAttribute(el, "for"))
        js.defineProperty("form", fn("get_form") { _, _ -> wrapNodeOrNull(el.findOwningForm()) }, jsGlobal.NOOP)
        js.defineProperty("labels", fn("get_labels") { _, _ -> wrapElementList(findLabelsForControl(el)) }, jsGlobal.NOOP)
        defineStringAttrProp(el, js, "name")
        js.defineProperty("type", fn("get_type") { _, _ -> jsGlobal.wrap("output") }, jsGlobal.NOOP)
        js.defineProperty("defaultValue", fn("get_defaultValue") { _, _ ->
            jsGlobal.wrap(outputDefaultValues[el] ?: el.textContent)
        }, fn("set_defaultValue") { _, p ->
            val v = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            outputDefaultValues[el] = v
            if (el !in outputValueDirtied) {
                el.textContent = v
            }
            Undefined
        })
        js.defineProperty("value", fn("get_value") { _, _ ->
            jsGlobal.wrap(el.textContent)
        }, fn("set_value") { _, p ->
            if (el !in outputDefaultValues) {
                outputDefaultValues[el] = el.textContent
            }
            outputValueDirtied.add(el)
            el.textContent = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            Undefined
        })
        js.defineProperty("labels", fn("get_labels") { _, _ ->
            wrapElementList(findLabelsForControl(el))
        }, jsGlobal.NOOP)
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
            if (v.isFinite() && v > 0.0) el.setAttribute("max", v.toString())
            Undefined
        })
        js.defineProperty("value", fn("get_value") { _, _ ->
            val max = resolveMax()
            val raw = resolveRawValue() ?: 0.0
            jsGlobal.wrap(raw.coerceIn(0.0, max))
        }, fn("set_value") { _, p ->
            val v = p.getOrNull(0)?.toDouble() ?: 0.0
            if (v.isFinite()) el.setAttribute("value", v.coerceAtLeast(0.0).toString())
            Undefined
        })
        js.defineProperty("position", fn("get_position") { _, _ ->
            val raw = resolveRawValue()
            if (raw == null) jsGlobal.wrap(-1.0)
            else jsGlobal.wrap((raw / resolveMax()).coerceIn(0.0, 1.0))
        }, jsGlobal.NOOP)
        js.defineProperty("labels", fn("get_labels") { _, _ ->
            wrapElementList(findLabelsForControl(el))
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

        js.defineProperty("min", fn("get_min") { _, _ -> jsGlobal.wrap(resolveMin()) },
            fn("set_min") { _, p -> p.getOrNull(0)?.toDouble()?.takeIf { it.isFinite() }?.let { el.setAttribute("min", it.toString()) }; Undefined })
        js.defineProperty("max", fn("get_max") { _, _ ->
            val min = resolveMin()
            jsGlobal.wrap(resolveMax(min))
        }, fn("set_max") { _, p -> p.getOrNull(0)?.toDouble()?.takeIf { it.isFinite() }?.let { el.setAttribute("max", it.toString()) }; Undefined })
        js.defineProperty("value", fn("get_value") { _, _ ->
            val min = resolveMin()
            val max = resolveMax(min)
            val v = el.getAttribute("value")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
            jsGlobal.wrap(v.coerceIn(min, max))
        }, fn("set_value") { _, p -> p.getOrNull(0)?.toDouble()?.takeIf { it.isFinite() }?.let { el.setAttribute("value", it.toString()) }; Undefined })
        js.defineProperty("low", fn("get_low") { _, _ ->
            val min = resolveMin()
            jsGlobal.wrap(resolveLow(min, resolveMax(min)))
        }, fn("set_low") { _, p -> p.getOrNull(0)?.toDouble()?.takeIf { it.isFinite() }?.let { el.setAttribute("low", it.toString()) }; Undefined })
        js.defineProperty("high", fn("get_high") { _, _ ->
            val min = resolveMin()
            val max = resolveMax(min)
            jsGlobal.wrap(resolveHigh(min, max, resolveLow(min, max)))
        }, fn("set_high") { _, p -> p.getOrNull(0)?.toDouble()?.takeIf { it.isFinite() }?.let { el.setAttribute("high", it.toString()) }; Undefined })
        js.defineProperty("optimum", fn("get_optimum") { _, _ ->
            val min = resolveMin()
            val max = resolveMax(min)
            val opt = el.getAttribute("optimum")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: ((min + max) / 2.0)
            jsGlobal.wrap(opt.coerceIn(min, max))
        }, fn("set_optimum") { _, p -> p.getOrNull(0)?.toDouble()?.takeIf { it.isFinite() }?.let { el.setAttribute("optimum", it.toString()) }; Undefined })
        js.defineProperty("labels", fn("get_labels") { _, _ ->
            wrapElementList(findLabelsForControl(el))
        }, jsGlobal.NOOP)
    }

    private fun attachOListApis(el: WebDomElement, js: GenericObject) {
        defineBoolAttrProp(el, js, "reversed")
        js.defineProperty("start", fn("get_start") { _, _ ->
            val explicit = el.getAttribute("start")?.toIntOrNull()
            val defaultStart = if (explicit != null) explicit else if (el.hasAttribute("reversed")) {
                el.children.count { it.lowerTagName == "li" }.coerceAtLeast(1)
            } else {
                1
            }
            jsGlobal.wrap(defaultStart.toDouble())
        }, fn("set_start") { _, p ->
            el.setAttribute("start", (p.getOrNull(0)?.toInt() ?: 1).toString())
            Undefined
        })
        defineStringAttrProp(el, js, "type")
    }

    private fun attachDialogApis(el: WebDomElement, js: GenericObject) {
        defineBoolAttrProp(el, js, "open")
        js.defineProperty("returnValue", fn("get_returnValue") { _, _ ->
            jsGlobal.wrap(dialogReturnValues[el].orEmpty())
        }, fn("set_returnValue") { _, p ->
            dialogReturnValues[el] = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            Undefined
        })
        js.setHidden("show", fn("show") { _, _ ->
            if (!el.hasAttribute("open")) el.setAttribute("open", "")
            Undefined
        })
        js.setHidden("showModal", fn("showModal") { _, _ ->
            if (!el.hasAttribute("open")) el.setAttribute("open", "")
            Undefined
        })
        js.setHidden("close", fn("close") { _, p ->
            val arg = p.getOrNull(0)
            if (arg != null && arg !== Undefined) {
                dialogReturnValues[el] = if (arg === Null) "" else arg.toString()
            }
            if (el.hasAttribute("open")) {
                el.removeAttribute("open")
                events.dispatchSimpleEvent(el, "close", bubbles = false, cancelable = false)
            }
            Undefined
        })
    }

    private fun attachAnchorRelAndPingApis(el: WebDomElement, js: GenericObject) {
        defineStringAttrProp(el, js, "ping")
        js.setHidden("relList", buildTokenListForAttribute(el, "rel"))
    }

    private fun findLabelsForControl(controlEl: WebDomElement): List<WebDomElement> {
        val docRoot = controlEl.ownerDocument?.documentElement ?: return emptyList()
        val out = ArrayList<WebDomElement>()
        val targetId = controlEl.id
        fun firstLabelable(root: WebDomNode): WebDomElement? {
            for (c in root.childNodes) {
                if (c is WebDomElement) {
                    if (c.lowerTagName in setOf("input", "select", "textarea", "button", "output", "progress", "meter")) return c
                    firstLabelable(c)?.let { return it }
                }
            }
            return null
        }
        fun walk(node: WebDomNode) {
            for (c in node.childNodes) {
                if (c is WebDomElement) {
                    if (c.lowerTagName == "label") {
                        val forAttr = c.getAttribute("for")
                        val matches = if (!forAttr.isNullOrEmpty()) {
                            targetId.isNotEmpty() && forAttr == targetId
                        } else {
                            firstLabelable(c) === controlEl
                        }
                        if (matches) out.add(c)
                    }
                    walk(c)
                }
            }
        }
        walk(docRoot)
        return out
    }

    private fun attachFormControlApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("type", fn("get_type") { _, _ -> jsGlobal.wrap(el.inputType) },
            fn("set_type") { _, p -> el.inputType = p.getOrNull(0)?.toString().orEmpty(); Undefined })
        js.defineProperty("name", fn("get_name") { _, _ -> jsGlobal.wrap(el.getAttribute("name").orEmpty()) },
            fn("set_name") { _, p -> el.setAttribute("name", p.getOrNull(0)?.toString().orEmpty()); Undefined })
        js.defineProperty("value", fn("get_value") { _, _ -> jsGlobal.wrap(el.value) },
            fn("set_value") { _, p -> el.value = p.getOrNull(0)?.toString().orEmpty(); Undefined })
        js.defineProperty("defaultValue", fn("get_defaultValue") { _, _ -> jsGlobal.wrap(el.defaultValue) },
            fn("set_defaultValue") { _, p -> el.defaultValue = p.getOrNull(0)?.toString().orEmpty(); Undefined })
        js.defineProperty("checked", fn("get_checked") { _, _ -> jsGlobal.wrap(el.checked) },
            fn("set_checked") { _, p -> el.checked = p.getOrNull(0)?.toBool() ?: false; Undefined })
        js.defineProperty("defaultChecked", fn("get_defaultChecked") { _, _ -> jsGlobal.wrap(el.defaultChecked) },
            fn("set_defaultChecked") { _, p -> el.defaultChecked = p.getOrNull(0)?.toBool() ?: false; Undefined })
        js.defineProperty("indeterminate", fn("get_indeterminate") { _, _ -> jsGlobal.wrap(el.isIndeterminateState) },
            fn("set_indeterminate") { _, p -> el.isIndeterminateState = p.getOrNull(0)?.toBool() ?: false; Undefined })
        js.defineProperty("disabled", fn("get_disabled") { _, _ -> jsGlobal.wrap(el.isEffectivelyDisabled()) },
            fn("set_disabled") { _, p -> if (p.getOrNull(0)?.toBool() == true) el.setAttribute("disabled", "") else el.removeAttribute("disabled"); Undefined })
        js.defineProperty("readOnly", fn("get_readOnly") { _, _ -> jsGlobal.wrap(el.hasAttribute("readonly")) },
            fn("set_readOnly") { _, p -> if (p.getOrNull(0)?.toBool() == true) el.setAttribute("readonly", "") else el.removeAttribute("readonly"); Undefined })
        js.defineProperty("required", fn("get_required") { _, _ -> jsGlobal.wrap(el.hasAttribute("required")) },
            fn("set_required") { _, p -> if (p.getOrNull(0)?.toBool() == true) el.setAttribute("required", "") else el.removeAttribute("required"); Undefined })
        js.defineProperty("form", fn("get_form") { _, _ -> wrapNodeOrNull(el.findOwningForm()) }, jsGlobal.NOOP)
        js.defineProperty("labels", fn("get_labels") { _, _ -> wrapElementList(findLabelsForControl(el)) }, jsGlobal.NOOP)

        if (el.lowerTagName == "select") {
            js.defineProperty("multiple", fn("get_multiple") { _, _ -> jsGlobal.wrap(el.hasAttribute("multiple")) },
                fn("set_multiple") { _, p -> if (p.getOrNull(0)?.toBool() == true) el.setAttribute("multiple", "") else el.removeAttribute("multiple"); Undefined })
            js.defineProperty("options", fn("get_options") { _, _ -> wrapElementList(el.collectOptions()) }, jsGlobal.NOOP)
            js.defineProperty("selectedOptions", fn("get_selectedOptions") { _, _ ->
                val opts = el.collectOptions()
                val sel = opts.filter { it.checked }.ifEmpty {
                    if (!el.hasAttribute("multiple") && opts.isNotEmpty()) listOf(opts.first()) else emptyList()
                }
                wrapElementList(sel)
            }, jsGlobal.NOOP)
            js.defineProperty("selectedIndex", fn("get_selectedIndex") { _, _ ->
                val opts = el.collectOptions()
                val idx = opts.indexOfFirst { it.checked }.let { if (it < 0 && !el.hasAttribute("multiple") && opts.isNotEmpty()) 0 else it }
                jsGlobal.wrap(idx.toDouble())
            }, fn("set_selectedIndex") { _, p ->
                val targetIdx = p.getOrNull(0)?.toInt() ?: -1
                val opts = el.collectOptions()
                opts.forEachIndexed { idx, opt -> opt.checked = (idx == targetIdx) }
                Undefined
            })
        }

        if (el.lowerTagName == "textarea" || el.lowerTagName == "input") {
            js.defineProperty("selectionStart", fn("get_selStart") { _, _ ->
                val len = el.value.length
                jsGlobal.wrap(el.selectionStartPos.coerceIn(0, len).toDouble())
            }, fn("set_selStart") { _, p ->
                val len = el.value.length
                el.selectionStartPos = (p.getOrNull(0)?.toInt() ?: 0).coerceIn(0, len)
                if (el.selectionEndPos < el.selectionStartPos) el.selectionEndPos = el.selectionStartPos
                Undefined
            })
            js.defineProperty("selectionEnd", fn("get_selEnd") { _, _ ->
                val len = el.value.length
                jsGlobal.wrap(el.selectionEndPos.coerceIn(0, len).toDouble())
            }, fn("set_selEnd") { _, p ->
                val len = el.value.length
                el.selectionEndPos = (p.getOrNull(0)?.toInt() ?: 0).coerceIn(0, len)
                if (el.selectionStartPos > el.selectionEndPos) el.selectionStartPos = el.selectionEndPos
                Undefined
            })
            js.setHidden("setSelectionRange", fn("setSelectionRange") { _, p ->
                val len = el.value.length
                val start = (p.getOrNull(0)?.toInt() ?: 0).coerceIn(0, len)
                val end = (p.getOrNull(1)?.toInt() ?: start).coerceIn(start, len)
                el.selectionStartPos = start
                el.selectionEndPos = end
                Undefined
            })
        }

        if (el.lowerTagName == "option") {
            js.defineProperty("selected", fn("get_selected") { _, _ -> jsGlobal.wrap(el.checked) },
                fn("set_selected") { _, p -> el.checked = p.getOrNull(0)?.toBool() ?: false; Undefined })
            js.defineProperty("text", fn("get_text") { _, _ -> jsGlobal.wrap(el.textContent) },
                fn("set_text") { _, p -> el.textContent = p.getOrNull(0)?.toString().orEmpty(); Undefined })
        }

        // Constraint validation
        val validityProxy = object : GenericObject(jsGlobal) {
            override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                val flags = el.computeValidityFlags()
                flags[key]?.let { return jsGlobal.wrap(it) }
                return super.get(key, _this, or)
            }
        }
        js.setHidden("validity", validityProxy)
        js.defineProperty("willValidate", fn("get_willValidate") { _, _ -> jsGlobal.wrap(el.willValidate()) }, jsGlobal.NOOP)
        js.defineProperty("validationMessage", fn("get_validationMessage") { _, _ -> jsGlobal.wrap(el.computeValidationMessage()) }, jsGlobal.NOOP)
        js.setHidden("setCustomValidity", fn("setCustomValidity") { _, p ->
            el.setCustomValidity(p.getOrNull(0)?.toString().orEmpty())
            Undefined
        })
        js.setHidden("checkValidity", fn("checkValidity") { _, _ ->
            val ok = !el.willValidate() || el.isValidityValid()
            if (!ok) {
                events.dispatchSimpleEvent(el, "invalid", bubbles = false, cancelable = true)
            }
            jsGlobal.wrap(ok)
        })
        js.setHidden("reportValidity", js.get("checkValidity"))
    }

    private fun attachIframeApis(el: WebDomElement, js: GenericObject) {
        val sandboxList = buildTokenListForAttribute(el, "sandbox", SUPPORTED_IFRAME_SANDBOX_TOKENS)
        js.defineProperty(
            "sandbox",
            fn("get_sandbox") { _, _ -> sandboxList },
            fn("set_sandbox") { _, p ->
                val arg = p.getOrNull(0)
                if (arg == null || arg === Null || arg === Undefined) {
                    el.removeAttribute("sandbox")
                } else {
                    el.setAttribute("sandbox", arg.toString())
                }
                Undefined
            }
        )
        defineStringAttrProp(el, js, "name")
        defineStringAttrProp(el, js, "allow")
        defineStringAttrProp(el, js, "referrerPolicy", "referrerpolicy")
        defineStringAttrProp(el, js, "loading")
    }

    private fun attachLabelApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("htmlFor", fn("get_htmlFor") { _, _ -> jsGlobal.wrap(el.getAttribute("for").orEmpty()) },
            fn("set_htmlFor") { _, p -> el.setAttribute("for", p.getOrNull(0)?.toString().orEmpty()); Undefined })
        js.defineProperty("control", fn("get_control") { _, _ ->
            val forId = el.getAttribute("for")
            val ctrl = if (!forId.isNullOrEmpty()) el.ownerDocument?.getElementById(forId) else {
                fun findCtrl(n: WebDomNode): WebDomElement? {
                    for (c in n.childNodes) {
                        if (c is WebDomElement) {
                            if (c.lowerTagName in setOf("input", "select", "textarea", "button")) return c
                            findCtrl(c)?.let { return it }
                        }
                    }
                    return null
                }
                findCtrl(el)
            }
            wrapNodeOrNull(ctrl)
        }, jsGlobal.NOOP)
    }

    private fun attachTableApis(el: WebDomElement, js: GenericObject) {
        when (el.lowerTagName) {
            "table" -> {
                js.defineProperty("tHead", fn("get_tHead") { _, _ -> wrapNodeOrNull(el.children.firstOrNull { it.lowerTagName == "thead" }) }, jsGlobal.NOOP)
                js.defineProperty("tFoot", fn("get_tFoot") { _, _ -> wrapNodeOrNull(el.children.firstOrNull { it.lowerTagName == "tfoot" }) }, jsGlobal.NOOP)
                js.defineProperty("tBodies", fn("get_tBodies") { _, _ -> wrapElementList(el.children.filter { it.lowerTagName == "tbody" }) }, jsGlobal.NOOP)
                js.defineProperty("rows", fn("get_rows") { _, _ -> wrapElementList(el.tableRows()) }, jsGlobal.NOOP)
                js.setHidden("insertRow", fn("insertRow") { _, p ->
                    val idx = p.getOrNull(0)?.takeIf { it !== Undefined }?.toInt() ?: -1
                    val rows = el.tableRows()
                    val doc = el.ownerDocument ?: engine.document
                    val tr = doc.createElement("tr")
                    val tbody = el.children.firstOrNull { it.lowerTagName == "tbody" }
                        ?: doc.createElement("tbody").also { el.appendChild(it) }
                    if (idx < 0 || idx >= rows.size) {
                        tbody.appendChild(tr)
                    } else {
                        val ref = rows[idx]
                        ref.parentNode?.insertBefore(tr, ref)
                    }
                    wrapNode(tr)
                })
            }
            "thead", "tbody", "tfoot" -> {
                js.defineProperty("rows", fn("get_rows") { _, _ ->
                    wrapElementList(el.children.filter { it.lowerTagName == "tr" })
                }, jsGlobal.NOOP)
                js.setHidden("insertRow", fn("insertRow") { _, p ->
                    val idx = p.getOrNull(0)?.takeIf { it !== Undefined }?.toInt() ?: -1
                    val rows = el.children.filter { it.lowerTagName == "tr" }
                    val doc = el.ownerDocument ?: engine.document
                    val tr = doc.createElement("tr")
                    if (idx < 0 || idx >= rows.size) {
                        el.appendChild(tr)
                    } else {
                        el.insertBefore(tr, rows[idx])
                    }
                    wrapNode(tr)
                })
            }
            "tr" -> {
                js.defineProperty("cells", fn("get_cells") { _, _ ->
                    wrapElementList(el.children.filter { it.lowerTagName == "td" || it.lowerTagName == "th" })
                }, jsGlobal.NOOP)
                js.setHidden("insertCell", fn("insertCell") { _, p ->
                    val idx = p.getOrNull(0)?.takeIf { it !== Undefined }?.toInt() ?: -1
                    val cells = el.children.filter { it.lowerTagName == "td" || it.lowerTagName == "th" }
                    val td = (el.ownerDocument ?: engine.document).createElement("td")
                    if (idx < 0 || idx >= cells.size) el.appendChild(td) else el.insertBefore(td, cells[idx])
                    wrapNode(td)
                })
            }
            "td", "th" -> {
                js.defineProperty("colSpan", fn("get_colSpan") { _, _ -> jsGlobal.wrap((el.getAttribute("colspan")?.toIntOrNull() ?: 1).coerceAtLeast(1).toDouble()) },
                    fn("set_colSpan") { _, p -> el.setAttribute("colspan", (p.getOrNull(0)?.toInt() ?: 1).coerceAtLeast(1).toString()); Undefined })
                js.defineProperty("rowSpan", fn("get_rowSpan") { _, _ -> jsGlobal.wrap((el.getAttribute("rowspan")?.toIntOrNull() ?: 1).coerceAtLeast(1).toDouble()) },
                    fn("set_rowSpan") { _, p -> el.setAttribute("rowspan", (p.getOrNull(0)?.toInt() ?: 1).coerceAtLeast(1).toString()); Undefined })
            }
        }
    }

    private fun buildClassListObject(el: WebDomElement): GenericObject {
        val tokenListProto = (jsGlobal.get("DOMTokenList", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        return object : GenericObject(tokenListProto, jsGlobal) {
            init {
                setHidden("add", fn("add") { _, p -> el.addClass(*p.map { it.toString() }.toTypedArray()); Undefined })
                setHidden("remove", fn("remove") { _, p -> el.removeClass(*p.map { it.toString() }.toTypedArray()); Undefined })
                setHidden("toggle", fn("toggle") { _, p ->
                    val tok = p.getOrNull(0)?.toString().orEmpty()
                    val force = p.getOrNull(1)?.takeIf { it !== Undefined }?.toBool()
                    jsGlobal.wrap(el.toggleClass(tok, force))
                })
                setHidden("contains", fn("contains") { _, p ->
                    jsGlobal.wrap(el.classOrder.contains(p.getOrNull(0)?.toString().orEmpty()))
                })
                setHidden("replace", fn("replace") { _, p ->
                    jsGlobal.wrap(el.replaceClass(p.getOrNull(0)?.toString().orEmpty(), p.getOrNull(1)?.toString().orEmpty()))
                })
                setHidden("item", fn("item") { _, p ->
                    val idx = p.getOrNull(0)?.toInt() ?: -1
                    if (idx in el.classOrder.indices) jsGlobal.wrap(el.classOrder[idx]) else Null
                })
                setHidden("toString", fn("toString") { _, _ -> jsGlobal.wrap(el.classOrder.joinToString(" ")) })
                attachTokenListIterators(this) { el.classOrder.toList() }
            }
            override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                if (key == "length") return jsGlobal.wrap(el.classOrder.size.toDouble())
                if (key == "value") return jsGlobal.wrap(el.classOrder.joinToString(" "))
                val idx = key.toIntOrNull()
                if (idx != null) return if (idx in el.classOrder.indices) jsGlobal.wrap(el.classOrder[idx]) else Undefined
                return super.get(key, _this, or)
            }
            override fun get(index: Int, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? =
                if (index in el.classOrder.indices) jsGlobal.wrap(el.classOrder[index]) else Undefined
        }
    }

    private fun buildTokenListForAttribute(
        el: WebDomElement,
        attrName: String,
        supportedTokens: Set<String>? = null
    ): GenericObject {
        fun readTokens(): MutableList<String> {
            val raw = el.getAttribute(attrName).orEmpty().trim()
            if (raw.isEmpty()) return ArrayList()
            val seen = LinkedHashSet<String>()
            for (tok in raw.split(WHITESPACE_SPLIT_REGEX)) {
                if (tok.isNotEmpty()) seen.add(tok)
            }
            return seen.toMutableList()
        }
        fun writeTokens(tokens: List<String>) {
            el.setAttribute(attrName, tokens.joinToString(" "))
        }
        val tokenListProto = (jsGlobal.get("DOMTokenList", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        return object : GenericObject(tokenListProto, jsGlobal) {
            init {
                setHidden("add", fn("add") { _, p ->
                    val list = readTokens()
                    for (arg in p) {
                        val tok = arg.toString().trim()
                        if (tok.isNotEmpty() && tok !in list) list.add(tok)
                    }
                    writeTokens(list)
                    Undefined
                })
                setHidden("remove", fn("remove") { _, p ->
                    val list = readTokens()
                    val toRemove = p.map { it.toString().trim() }.toSet()
                    if (list.removeAll(toRemove)) writeTokens(list)
                    Undefined
                })
                setHidden("toggle", fn("toggle") { _, p ->
                    val tok = p.getOrNull(0)?.toString()?.trim().orEmpty()
                    if (tok.isEmpty()) return@fn jsGlobal.wrap(false)
                    val force = p.getOrNull(1)?.takeIf { it !== Undefined }?.toBool()
                    val list = readTokens()
                    val has = tok in list
                    val target = force ?: !has
                    if (target && !has) {
                        list.add(tok)
                        writeTokens(list)
                    } else if (!target && has) {
                        list.remove(tok)
                        writeTokens(list)
                    }
                    jsGlobal.wrap(target)
                })
                setHidden("contains", fn("contains") { _, p ->
                    jsGlobal.wrap(p.getOrNull(0)?.toString().orEmpty() in readTokens())
                })
                setHidden("replace", fn("replace") { _, p ->
                    val oldTok = p.getOrNull(0)?.toString()?.trim().orEmpty()
                    val newTok = p.getOrNull(1)?.toString()?.trim().orEmpty()
                    val list = readTokens()
                    val idx = list.indexOf(oldTok)
                    if (idx < 0 || newTok.isEmpty()) {
                        jsGlobal.wrap(false)
                    } else {
                        list[idx] = newTok
                        writeTokens(list.distinct())
                        jsGlobal.wrap(true)
                    }
                })
                setHidden("item", fn("item") { _, p ->
                    val idx = p.getOrNull(0)?.toInt() ?: -1
                    val list = readTokens()
                    if (idx in list.indices) jsGlobal.wrap(list[idx]) else Null
                })
                setHidden("supports", fn("supports") { _, p ->
                    if (supportedTokens == null) {
                        throw JSError.JavaException("TypeError", "DOMTokenList has no supported tokens for '$attrName'")
                    }
                    val tok = p.getOrNull(0)?.toString()?.trim()?.lowercase().orEmpty()
                    jsGlobal.wrap(tok in supportedTokens)
                })
                setHidden("toString", fn("toString") { _, _ -> jsGlobal.wrap(el.getAttribute(attrName).orEmpty()) })
                attachTokenListIterators(this) { readTokens() }
            }
            override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                val list = readTokens()
                if (key == "length") return jsGlobal.wrap(list.size.toDouble())
                if (key == "value") return jsGlobal.wrap(el.getAttribute(attrName).orEmpty())
                val idx = key.toIntOrNull()
                if (idx != null) return if (idx in list.indices) jsGlobal.wrap(list[idx]) else Undefined
                return super.get(key, _this, or)
            }
            override fun get(index: Int, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                val list = readTokens()
                return if (index in list.indices) jsGlobal.wrap(list[index]) else Undefined
            }
        }
    }

    private fun attachTokenListIterators(tokenList: GenericObject, readTokens: () -> List<String>) {
        val valuesFn = fn("values") { _, _ ->
            NjsEs6Polyfills.createJsIterator(jsGlobal, readTokens().map { jsGlobal.wrap(it) })
        }
        tokenList.setHidden("values", valuesFn)
        tokenList.set(jsGlobal.Symbol.iteratorSymbol, valuesFn)
        tokenList.setHidden("keys", fn("keys") { _, _ ->
            val count = readTokens().size
            NjsEs6Polyfills.createJsIterator(jsGlobal, List(count) { idx -> jsGlobal.wrap(idx.toDouble()) })
        })
        tokenList.setHidden("entries", fn("entries") { _, _ ->
            val list = readTokens()
            NjsEs6Polyfills.createJsIterator(jsGlobal, list.mapIndexed { idx, tok ->
                GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap(idx.toDouble()), jsGlobal.wrap(tok)))
            })
        })
        tokenList.setHidden("forEach", fn("forEach") { _, p ->
            val cb = p.getOrNull(0) as? BaseFunction ?: return@fn Undefined
            val thisArg = p.getOrNull(1) ?: Undefined
            val list = readTokens()
            for ((idx, tok) in list.withIndex()) {
                cb.call(thisArg, jsGlobal.wrap(tok), jsGlobal.wrap(idx.toDouble()), tokenList)
            }
            Undefined
        })
    }

    private fun buildDatasetObject(el: WebDomElement): GenericObject = object : GenericObject(jsGlobal) {
        override fun keys(): Set<String> =
            el.attributesMap.keys.filter { it.startsWith("data-") }.map { toCamelCase(it.removePrefix("data-")) }.toSet()

        override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
            val attrName = "data-" + toKebabCase(key)
            return el.getAttribute(attrName)?.let { jsGlobal.wrap(it) } ?: super.get(key, _this, or)
        }

        override fun set(key: String, value: BaseObject, _this: BaseObject, or: Or<Unit>) {
            el.setAttribute("data-" + toKebabCase(key), value.toString())
        }

        override fun delete(key: String, or: Or<Boolean>): Boolean {
            el.removeAttribute("data-" + toKebabCase(key))
            return true
        }

        override fun deleteProperty(key: String): Boolean {
            el.removeAttribute("data-" + toKebabCase(key))
            return true
        }
    }

    private fun buildInlineStyleObject(el: WebDomElement): GenericObject = object : GenericObject(jsGlobal) {
        init {
            setHidden("setProperty", fn("setProperty") { _, p ->
                val prop = p.getOrNull(0)?.toString().orEmpty()
                val valStr = p.getOrNull(1)?.toString().orEmpty()
                val prio = p.getOrNull(2)?.takeIf { it !== Undefined }?.toString().orEmpty()
                el.setInlineStyleProperty(prop, valStr, prio)
                Undefined
            })
            setHidden("getPropertyValue", fn("getPropertyValue") { _, p ->
                jsGlobal.wrap(el.getInlineStyleProperty(p.getOrNull(0)?.toString().orEmpty()))
            })
            setHidden("getPropertyPriority", fn("getPropertyPriority") { _, p ->
                jsGlobal.wrap(el.getInlineStylePriority(p.getOrNull(0)?.toString().orEmpty()))
            })
            setHidden("removeProperty", fn("removeProperty") { _, p ->
                jsGlobal.wrap(el.removeInlineStyleProperty(p.getOrNull(0)?.toString().orEmpty()))
            })
        }

        override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
            if (key == "cssText") return jsGlobal.wrap(el.cssText())
            super.get(key, _this, Scopable.OR_NULL)?.let { return it }
            return jsGlobal.wrap(el.getInlineStyleProperty(key))
        }

        override fun set(key: String, value: BaseObject, _this: BaseObject, or: Or<Unit>) {
            if (key == "cssText") {
                el.setCssText(value.toString())
            } else {
                val v = if (value === Null || value === Undefined) "" else value.toString()
                el.setInlineStyleProperty(key, v)
            }
        }
    }

    private fun attrNodeWrapper(ownerEl: WebDomElement?, name: String, initialValue: String): GenericObject =
        GenericObject(jsGlobal).apply {
            var detachedValue = initialValue
            set("name", jsGlobal.wrap(name))
            set("localName", jsGlobal.wrap(name.substringAfter(':')))
            set("specified", jsGlobal.wrap(true))
            set("ownerElement", if (ownerEl != null) wrapNode(ownerEl) else Null)
            defineProperty(
                "value",
                fn("get_attr_value") { _, _ ->
                    val cur = ownerEl?.getAttribute(name) ?: detachedValue
                    jsGlobal.wrap(cur)
                },
                fn("set_attr_value") { _, p ->
                    val next = p.getOrNull(0)?.toString().orEmpty()
                    detachedValue = next
                    ownerEl?.setAttribute(name, next)
                    Undefined
                }
            )
        }

    private fun appendNodeOrText(parent: WebDomNode, arg: BaseObject) {
        val n = unwrapNode(arg)
        if (n != null) parent.appendChild(n)
        else parent.appendChild((parent.ownerDocument ?: engine.document).createTextNode(arg.toString()))
    }

    private fun insertNodeOrTextBefore(parent: WebDomNode, arg: BaseObject, ref: WebDomNode?) {
        val n = unwrapNode(arg)
        if (n != null) parent.insertBefore(n, ref)
        else parent.insertBefore((parent.ownerDocument ?: engine.document).createTextNode(arg.toString()), ref)
    }

    private fun requireDomNode(jsObj: BaseObject?): WebDomNode =
        unwrapNode(jsObj) ?: throw JSError.JavaException("TypeError", "Expected a DOM Node instance")

    private fun requireDomElement(jsObj: BaseObject?, method: String = ""): WebDomElement =
        unwrapElement(jsObj) ?: run {
            val kind = when {
                jsObj == null -> "null"
                jsObj === Undefined -> "undefined"
                jsObj === Null -> "js-null"
                else -> {
                    val ctorName = jsObj.get("constructor", Scopable.OR_NULL)?.get("name", Scopable.OR_NULL)?.toString()
                    val isProp = jsObj.get("is", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    val nodeType = jsObj.get("nodeType", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    val hasNode = jsObj.get("node", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } != null
                    "${jsObj.typeOf()}/${jsObj::class.simpleName}/ctor=$ctorName/is=$isProp/nt=$nodeType/hasNode=$hasNode"
                }
            }
            val methodInfo = if (method.isNotEmpty()) ", method=$method" else ""
            throw JSError.JavaException("TypeError", "Expected a DOM Element instance ($kind$methodInfo)")
        }

    private fun requireDomFragment(jsObj: BaseObject?): WebDomDocumentFragment =
        (unwrapNode(jsObj) as? WebDomDocumentFragment)
            ?: throw JSError.JavaException("TypeError", "Expected a DOM DocumentFragment instance")

    private fun requireDomDocument(jsObj: BaseObject?): WebDomDocument =
        (unwrapNode(jsObj) as? WebDomDocument)
            ?: throw JSError.JavaException("TypeError", "Expected a DOM Document instance")

    private fun installNodePrototypeMethods(nodeCtor: AbstractFunction) {
        val proto = nodeCtor.prototype() as GenericObject
        val constants = listOf(
            "ELEMENT_NODE" to 1.0,
            "ATTRIBUTE_NODE" to 2.0,
            "TEXT_NODE" to 3.0,
            "CDATA_SECTION_NODE" to 4.0,
            "PROCESSING_INSTRUCTION_NODE" to 7.0,
            "COMMENT_NODE" to 8.0,
            "DOCUMENT_NODE" to 9.0,
            "DOCUMENT_TYPE_NODE" to 10.0,
            "DOCUMENT_FRAGMENT_NODE" to 11.0
        )
        for ((k, v) in constants) {
            nodeCtor.setHidden(k, jsGlobal.wrap(v))
            proto.setHidden(k, jsGlobal.wrap(v))
        }
        defineConfigurableAccessor(proto, "nodeType", fn("get_nodeType") { _this, _ ->
            jsGlobal.wrap(requireDomNode(_this).nodeType.toDouble())
        })
        defineConfigurableAccessor(proto, "nodeName", fn("get_nodeName") { _this, _ ->
            jsGlobal.wrap(requireDomNode(_this).nodeName)
        })
        defineConfigurableAccessor(proto, "nodeValue", fn("get_nodeValue") { _this, _ ->
            requireDomNode(_this).nodeValue?.let { jsGlobal.wrap(it) } ?: Null
        }, fn("set_nodeValue") { _this, args ->
            requireDomNode(_this).nodeValue = args.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            Undefined
        })
        defineConfigurableAccessor(proto, "textContent", fn("get_textContent") { _this, _ ->
            val node = requireDomNode(_this)
            if (node is WebDomDocument || node is WebDomDocumentType) Null else jsGlobal.wrap(node.textContent)
        }, fn("set_textContent") { _this, args ->
            val node = requireDomNode(_this)
            if (node !is WebDomDocument && node !is WebDomDocumentType) {
                node.textContent = args.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            }
            Undefined
        })
        defineConfigurableAccessor(proto, "ownerDocument", fn("get_ownerDocument") { _this, _ ->
            wrapNodeOrNull(requireDomNode(_this).ownerDocument)
        })
        defineConfigurableAccessor(proto, "baseURI", fn("get_baseURI") { _this, _ ->
            val node = requireDomNode(_this)
            val rawDocUrl = node.ownerDocument?.url ?: engine.document.url
            jsGlobal.wrap(engine.resolveDocumentBaseUrl(rawDocUrl))
        })
        defineConfigurableAccessor(proto, "parentNode", fn("get_parentNode") { _this, _ ->
            wrapNodeOrNull(requireDomNode(_this).parentNode)
        })
        defineConfigurableAccessor(proto, "parentElement", fn("get_parentElement") { _this, _ ->
            wrapNodeOrNull(requireDomNode(_this).parentElement)
        })
        defineConfigurableAccessor(proto, "firstChild", fn("get_firstChild") { _this, _ ->
            wrapNodeOrNull(requireDomNode(_this).firstChild)
        })
        defineConfigurableAccessor(proto, "lastChild", fn("get_lastChild") { _this, _ ->
            wrapNodeOrNull(requireDomNode(_this).lastChild)
        })
        defineConfigurableAccessor(proto, "previousSibling", fn("get_previousSibling") { _this, _ ->
            wrapNodeOrNull(requireDomNode(_this).previousSibling)
        })
        defineConfigurableAccessor(proto, "nextSibling", fn("get_nextSibling") { _this, _ ->
            wrapNodeOrNull(requireDomNode(_this).nextSibling)
        })
        defineConfigurableAccessor(proto, "isConnected", fn("get_isConnected") { _this, _ ->
            jsGlobal.wrap(requireDomNode(_this).isConnected)
        })
        defineConfigurableAccessor(proto, "childNodes", fn("get_childNodes") { _this, _ ->
            wrapElementList(requireDomNode(_this).childNodes)
        })
        defineConfigurableAccessor(proto, "previousElementSibling", fn("get_previousElementSibling") { _this, _ ->
            wrapNodeOrNull(requireDomNode(_this).previousElementSibling)
        })
        defineConfigurableAccessor(proto, "nextElementSibling", fn("get_nextElementSibling") { _this, _ ->
            wrapNodeOrNull(requireDomNode(_this).nextElementSibling)
        })
        proto.setHidden("hasChildNodes", fn("hasChildNodes") { _this, _ ->
            jsGlobal.wrap(requireDomNode(_this).hasChildNodes())
        })
        proto.setHidden("contains", fn("contains") { _this, p ->
            jsGlobal.wrap(requireDomNode(_this).contains(unwrapNode(p.getOrNull(0))))
        })
        proto.setHidden("appendChild", fn("appendChild") { _this, p ->
            val node = requireDomNode(_this)
            val child = requireDomNode(p.getOrNull(0))
            node.appendChild(child)
            wrapNode(child)
        })
        proto.setHidden("insertBefore", fn("insertBefore") { _this, p ->
            val node = requireDomNode(_this)
            val newChild = requireDomNode(p.getOrNull(0))
            val ref = p.getOrNull(1)?.takeIf { it !== Null && it !== Undefined }?.let { requireDomNode(it) }
            node.insertBefore(newChild, ref)
            wrapNode(newChild)
        })
        proto.setHidden("removeChild", fn("removeChild") { _this, p ->
            val node = requireDomNode(_this)
            val child = requireDomNode(p.getOrNull(0))
            node.removeChild(child)
            wrapNode(child)
        })
        proto.setHidden("replaceChild", fn("replaceChild") { _this, p ->
            val node = requireDomNode(_this)
            val newC = requireDomNode(p.getOrNull(0))
            val oldC = requireDomNode(p.getOrNull(1))
            node.replaceChild(newC, oldC)
            wrapNode(oldC)
        })
        proto.setHidden("normalize", fn("normalize") { _this, _ ->
            requireDomNode(_this).normalize()
            Undefined
        })
        proto.setHidden("cloneNode", fn("cloneNode") { _this, p ->
            val orig = requireDomNode(_this)
            val deep = p.getOrNull(0)?.toBool() ?: false
            val cloned = orig.cloneNode(deep)
            val isInert = orig is WebDomDocumentFragment && orig.isInertTemplateContent
            if (!isInert && cloned.ownerDocument === engine.document) {
                customElementsRegistry?.upgradeAnyDefinedSubtree(cloned)
            }
            wrapNode(cloned)
        })
        proto.setHidden("compareDocumentPosition", fn("compareDocumentPosition") { _this, p ->
            val node = requireDomNode(_this)
            val other = unwrapNode(p.getOrNull(0)) ?: return@fn jsGlobal.wrap(1.0)
            jsGlobal.wrap(node.compareDocumentPosition(other).toDouble())
        })
        proto.setHidden("getRootNode", fn("getRootNode") { _this, p ->
            val arg = p.getOrNull(0)
            val composed = (arg as? GenericObject)?.get("composed", Scopable.OR_NULL)?.toBool() ?: false
            wrapNode(requireDomNode(_this).getRootNode(composed))
        })
    }

    private fun installElementPrototypeMethods(elemCtor: AbstractFunction) {
        val proto = elemCtor.prototype() as GenericObject
        defineConfigurableAccessor(proto, "tagName", fn("get_tagName") { _this, _ ->
            jsGlobal.wrap(requireDomElement(_this, "tagName").tagName)
        })
        defineConfigurableAccessor(proto, "localName", fn("get_localName") { _this, _ ->
            jsGlobal.wrap(requireDomElement(_this, "localName").localName)
        })
        defineConfigurableAccessor(proto, "namespaceURI", fn("get_namespaceURI") { _this, _ ->
            requireDomElement(_this, "namespaceURI").namespaceURI?.let { jsGlobal.wrap(it) } ?: Null
        })
        defineConfigurableAccessor(proto, "id", fn("get_id") { _this, _ ->
            jsGlobal.wrap(requireDomElement(_this, "id").id)
        }, fn("set_id") { _this, p ->
            requireDomElement(_this, "id").id = p.getOrNull(0)?.toString().orEmpty()
            Undefined
        })
        defineConfigurableAccessor(proto, "className", fn("get_className") { _this, _ ->
            jsGlobal.wrap(requireDomElement(_this, "className").className)
        }, fn("set_className") { _this, p ->
            requireDomElement(_this, "className").className = p.getOrNull(0)?.toString().orEmpty()
            Undefined
        })
        defineConfigurableAccessor(proto, "innerHTML", fn("get_innerHTML") { _this, _ ->
            jsGlobal.wrap(requireDomElement(_this, "innerHTML").innerHTML)
        }, fn("set_innerHTML") { _this, p ->
            val el = requireDomElement(_this, "innerHTML")
            el.innerHTML = p.getOrNull(0)?.takeIf { it !== Null }?.toString().orEmpty()
            if (!el.isTemplateTag && el.ownerDocument === engine.document) {
                for (c in el.childNodes.toList()) {
                    customElementsRegistry?.upgradeAnyDefinedSubtree(c)
                }
            }
            Undefined
        })
        defineConfigurableAccessor(proto, "outerHTML", fn("get_outerHTML") { _this, _ ->
            jsGlobal.wrap(requireDomElement(_this, "outerHTML").outerHTML)
        }, fn("set_outerHTML") { _this, p ->
            requireDomElement(_this, "outerHTML").outerHTML = p.getOrNull(0)?.takeIf { it !== Null }?.toString().orEmpty()
            Undefined
        })
        defineConfigurableAccessor(proto, "shadowRoot", fn("get_shadowRoot") { _this, _ ->
            val sr = requireDomElement(_this, "shadowRoot").shadowRoot
            if (sr != null && sr.mode == "open") wrapNode(sr) else Null
        })
        defineConfigurableAccessor(proto, "children", fn("get_children") { _this, _ ->
            wrapElementList(requireDomElement(_this, "children").children)
        })
        defineConfigurableAccessor(proto, "childElementCount", fn("get_childElementCount") { _this, _ ->
            jsGlobal.wrap(requireDomElement(_this, "childElementCount").childElementCount.toDouble())
        })
        defineConfigurableAccessor(proto, "firstElementChild", fn("get_firstElementChild") { _this, _ ->
            wrapNodeOrNull(requireDomElement(_this, "firstElementChild").firstElementChild)
        })
        defineConfigurableAccessor(proto, "lastElementChild", fn("get_lastElementChild") { _this, _ ->
            wrapNodeOrNull(requireDomElement(_this, "lastElementChild").lastElementChild)
        })
        proto.setHidden("getAttribute", fn("getAttribute") { _this, p ->
            requireDomElement(_this, "getAttribute").getAttribute(p.getOrNull(0)?.toString().orEmpty())?.let { jsGlobal.wrap(it) } ?: Null
        })
        proto.setHidden("setAttribute", fn("setAttribute") { _this, p ->
            val el = requireDomElement(_this, "setAttribute")
            val attrName = p.getOrNull(0)?.toString().orEmpty()
            val attrValue = p.getOrNull(1)?.toString().orEmpty()
            el.setAttribute(attrName, attrValue)
            val attrLower = attrName.lowercase()
            if (attrLower.startsWith("on") && attrLower.length > 2) {
                explicitEventHandlers[el]?.remove(attrLower)
                val compiledFn = compileInlineEventHandler(attrLower, attrValue)
                val map = compiledAttrEventHandlers.getOrPut(el) { LinkedHashMap() }
                if (compiledFn != null) {
                    map[attrLower] = compiledFn
                    if (attrLower !in GLOBAL_EVENT_HANDLER_SET) {
                        (_this as? GenericObject)?.setHidden(attrLower, compiledFn)
                    }
                } else {
                    map.remove(attrLower)
                }
            }
            Undefined
        })
        proto.setHidden("removeAttribute", fn("removeAttribute") { _this, p ->
            val el = requireDomElement(_this, "removeAttribute")
            val attrName = p.getOrNull(0)?.toString().orEmpty()
            el.removeAttribute(attrName)
            val attrLower = attrName.lowercase()
            if (attrLower.startsWith("on") && attrLower.length > 2) {
                compiledAttrEventHandlers[el]?.remove(attrLower)
                if (attrLower !in GLOBAL_EVENT_HANDLER_SET && explicitEventHandlers[el]?.containsKey(attrLower) != true) {
                    (_this as? GenericObject)?.setHidden(attrLower, Null)
                }
            }
            Undefined
        })
        proto.setHidden("hasAttribute", fn("hasAttribute") { _this, p ->
            jsGlobal.wrap(requireDomElement(_this, "hasAttribute").hasAttribute(p.getOrNull(0)?.toString().orEmpty()))
        })
        proto.setHidden("hasAttributes", fn("hasAttributes") { _this, _ ->
            jsGlobal.wrap(requireDomElement(_this, "hasAttributes").attributesMap.isNotEmpty())
        })
        proto.setHidden("toggleAttribute", fn("toggleAttribute") { _this, p ->
            val name = p.getOrNull(0)?.toString().orEmpty()
            val force = p.getOrNull(1)?.takeIf { it !== Undefined }?.toBool()
            jsGlobal.wrap(requireDomElement(_this, "toggleAttribute").toggleAttribute(name, force))
        })
        proto.setHidden("getAttributeNames", fn("getAttributeNames") { _this, _ ->
            val names = requireDomElement(_this, "getAttributeNames").getAttributeNames()
            GenericArray(jsGlobal, jsGlobal.Array, names.map { jsGlobal.wrap(it) as BaseObject? }.toTypedArray())
        })
        proto.setHidden("setAttributeNS", fn("setAttributeNS") { _this, p ->
            requireDomElement(_this, "setAttributeNS").setAttribute(p.getOrNull(1)?.toString()?.substringAfter(':') ?: "", p.getOrNull(2)?.toString().orEmpty())
            Undefined
        })
        proto.setHidden("getAttributeNS", fn("getAttributeNS") { _this, p ->
            requireDomElement(_this, "getAttributeNS").getAttribute(p.getOrNull(1)?.toString()?.substringAfter(':') ?: "")?.let { jsGlobal.wrap(it) } ?: Null
        })
        proto.setHidden("querySelector", fn("querySelector") { _this, p ->
            wrapNodeOrNull(requireDomElement(_this, "querySelector").querySelector(p.getOrNull(0)?.toString().orEmpty()))
        })
        proto.setHidden("querySelectorAll", fn("querySelectorAll") { _this, p ->
            wrapElementList(requireDomElement(_this, "querySelectorAll").querySelectorAll(p.getOrNull(0)?.toString().orEmpty()))
        })
        proto.setHidden("getElementsByTagName", fn("getElementsByTagName") { _this, p ->
            val out = ArrayList<WebDomElement>()
            requireDomElement(_this, "getElementsByTagName").collectDescendantsByTagName(p.getOrNull(0)?.toString().orEmpty(), out)
            wrapElementList(out)
        })
        proto.setHidden("getElementsByClassName", fn("getElementsByClassName") { _this, p ->
            val tokens = p.getOrNull(0)?.toString().orEmpty().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val out = ArrayList<WebDomElement>()
            requireDomElement(_this, "getElementsByClassName").collectDescendantsByClassName(tokens, out)
            wrapElementList(out)
        })
        proto.setHidden("matches", fn("matches") { _this, p ->
            jsGlobal.wrap(requireDomElement(_this, "matches").matches(p.getOrNull(0)?.toString().orEmpty()))
        })
        proto.setHidden("closest", fn("closest") { _this, p ->
            wrapNodeOrNull(requireDomElement(_this, "closest").closest(p.getOrNull(0)?.toString().orEmpty()))
        })
        proto.setHidden("remove", fn("remove") { _this, _ ->
            requireDomElement(_this, "remove").remove()
            Undefined
        })
        proto.setHidden("append", fn("append") { _this, params ->
            val el = requireDomElement(_this, "append")
            for (p in params) appendNodeOrText(el, p)
            Undefined
        })
        proto.setHidden("prepend", fn("prepend") { _this, params ->
            val el = requireDomElement(_this, "prepend")
            val first = el.firstChild
            for (p in params) insertNodeOrTextBefore(el, p, first)
            Undefined
        })
        proto.setHidden("before", fn("before") { _this, params ->
            val el = requireDomElement(_this, "before")
            val pNode = el.parentNode ?: return@fn Undefined
            for (p in params) insertNodeOrTextBefore(pNode, p, el)
            Undefined
        })
        proto.setHidden("after", fn("after") { _this, params ->
            val el = requireDomElement(_this, "after")
            val pNode = el.parentNode ?: return@fn Undefined
            val next = el.nextSibling
            for (p in params) insertNodeOrTextBefore(pNode, p, next)
            Undefined
        })
        proto.setHidden("replaceWith", fn("replaceWith") { _this, params ->
            val el = requireDomElement(_this, "replaceWith")
            val pNode = el.parentNode ?: return@fn Undefined
            val next = el.nextSibling
            pNode.removeChild(el)
            for (p in params) insertNodeOrTextBefore(pNode, p, next)
            Undefined
        })
        proto.setHidden("insertAdjacentHTML", fn("insertAdjacentHTML") { _this, p ->
            val el = requireDomElement(_this, "insertAdjacentHTML")
            val position = p.getOrNull(0)?.toString()?.lowercase().orEmpty()
            val html = p.getOrNull(1)?.toString().orEmpty()
            val doc = el.ownerDocument ?: engine.document
            val ctx = if (position == "beforebegin" || position == "afterend") el.parentElement else el
            val parsed = WebDomHtmlParser.parseFragment(html, ctx, doc)
            when (position) {
                "beforebegin" -> el.parentNode?.let { par -> for (n in parsed) par.insertBefore(n, el) }
                "afterbegin" -> {
                    val first = el.firstChild
                    for (n in parsed) el.insertBefore(n, first)
                }
                "beforeend" -> for (n in parsed) el.appendChild(n)
                "afterend" -> el.parentNode?.let { par ->
                    val nxt = el.nextSibling
                    for (n in parsed) par.insertBefore(n, nxt)
                }
            }
            Undefined
        })
        proto.setHidden("insertAdjacentElement", fn("insertAdjacentElement") { _this, p ->
            val el = requireDomElement(_this, "insertAdjacentElement")
            val position = p.getOrNull(0)?.toString()?.lowercase().orEmpty()
            val targetEl = requireDomElement(p.getOrNull(1), "insertAdjacentElement.arg1")
            val inserted = when (position) {
                "beforebegin" -> el.parentNode?.insertBefore(targetEl, el)
                "afterbegin" -> el.insertBefore(targetEl, el.firstChild)
                "beforeend" -> el.appendChild(targetEl)
                "afterend" -> el.parentNode?.insertBefore(targetEl, el.nextSibling)
                else -> null
            }
            if (inserted != null) wrapNode(targetEl) else Null
        })
        proto.setHidden("focus", fn("focus") { _this, _ ->
            val el = requireDomElement(_this, "focus")
            val doc = el.ownerDocument
            val prev = doc?.activeElement
            if (prev != null && prev !== el) {
                prev.isFocusedState = false
                events.dispatchSimpleEvent(prev, "blur", bubbles = false, composed = true)
                events.dispatchSimpleEvent(prev, "focusout", bubbles = true, composed = true)
            }
            el.isFocusedState = true
            doc?.activeElement = el
            events.dispatchSimpleEvent(el, "focus", bubbles = false, composed = true)
            events.dispatchSimpleEvent(el, "focusin", bubbles = true, composed = true)
            Undefined
        })
        proto.setHidden("blur", fn("blur") { _this, _ ->
            val el = requireDomElement(_this, "blur")
            if (el.isFocusedState || el.ownerDocument?.activeElement === el) {
                el.isFocusedState = false
                if (el.ownerDocument?.activeElement === el) el.ownerDocument?.activeElement = null
                events.dispatchSimpleEvent(el, "blur", bubbles = false, composed = true)
                events.dispatchSimpleEvent(el, "focusout", bubbles = true, composed = true)
            }
            Undefined
        })
        proto.setHidden("click", fn("click") { _this, _ ->
            events.dispatchSimpleEvent(requireDomElement(_this, "click"), "click", bubbles = true, cancelable = true, composed = true)
            Undefined
        })
        proto.setHidden("attachShadow", fn("attachShadow") { _this, p ->
            val el = requireDomElement(_this, "attachShadow")
            if (!engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_SHADOW_DOM, true)) {
                throw JSError.JavaException("NotSupportedError", "Shadow DOM is disabled by runtime capabilities")
            }
            val initObj = p.getOrNull(0)
            val mode = initObj?.get("mode", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toString() ?: "open"
            val delegatesFocus = initObj?.get("delegatesFocus", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
            wrapNode(el.attachShadow(mode, delegatesFocus))
        })
        proto.setHidden("animate", fn("animate") { _this, params ->
            val el = requireDomElement(_this, "animate")
            val keyframes = params.getOrNull(0) ?: Null
            val options = params.getOrNull(1) ?: Undefined
            elementAnimateHandler?.invoke(el, keyframes, options)?.let { return@fn it }
            val kfCtor = jsGlobal.get("KeyframeEffect", Scopable.OR_NULL) as? BaseFunction
            val animCtor = jsGlobal.get("Animation", Scopable.OR_NULL) as? BaseFunction
            val effect = kfCtor?.construct(_this, keyframes, options) ?: Null
            val docTimeline = el.ownerDocument?.let { findWrappedNode(it) }?.get("timeline", Scopable.OR_NULL)
                ?: jsGlobal.get("document", Scopable.OR_NULL)?.get("timeline", Scopable.OR_NULL)
                ?: Null
            animCtor?.construct(effect, docTimeline) ?: GenericObject(jsGlobal)
        })
        proto.setHidden("getAnimations", fn("getAnimations") { _this, _ ->
            val el = unwrapElement(_this)
            if (el != null) {
                elementGetAnimationsHandler?.invoke(el)?.let { return@fn it }
            }
            GenericArray(jsGlobal)
        })
    }

    private fun installHtmlElementPrototypeProperties(htmlElemCtor: AbstractFunction) {
        val proto = htmlElemCtor.prototype() as GenericObject
        defineConfigurableAccessor(proto, "hidden", fn("get_hidden") { _this, _ ->
            jsGlobal.wrap(requireDomElement(_this, "hidden").hasAttribute("hidden"))
        }, fn("set_hidden") { _this, p ->
            val el = requireDomElement(_this, "hidden")
            if (p.getOrNull(0)?.toBool() == true) el.setAttribute("hidden", "") else el.removeAttribute("hidden")
            Undefined
        })
        defineConfigurableAccessor(proto, "innerText", fn("get_innerText") { _this, _ ->
            jsGlobal.wrap(requireDomElement(_this, "innerText").textContent)
        }, fn("set_innerText") { _this, p ->
            requireDomElement(_this, "innerText").textContent =
                p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            Undefined
        })
        defineConfigurableAccessor(proto, "title", fn("get_title") { _this, _ ->
            jsGlobal.wrap(requireDomElement(_this, "title").getAttribute("title").orEmpty())
        }, fn("set_title") { _this, p ->
            val el = requireDomElement(_this, "title")
            val v = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString()
            if (v == null) el.removeAttribute("title") else el.setAttribute("title", v)
            Undefined
        })
        defineConfigurableAccessor(proto, "dir", fn("get_dir") { _this, _ ->
            jsGlobal.wrap(requireDomElement(_this, "dir").getAttribute("dir").orEmpty())
        }, fn("set_dir") { _this, p ->
            val el = requireDomElement(_this, "dir")
            val v = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString()
            if (v == null) el.removeAttribute("dir") else el.setAttribute("dir", v)
            Undefined
        })
        defineConfigurableAccessor(proto, "tabIndex", fn("get_tabIndex") { _this, _ ->
            jsGlobal.wrap((requireDomElement(_this, "tabIndex").getAttribute("tabindex")?.toIntOrNull() ?: -1).toDouble())
        }, fn("set_tabIndex") { _this, p ->
            val el = requireDomElement(_this, "tabIndex")
            val v = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toInt()
            if (v == null) el.removeAttribute("tabindex") else el.setAttribute("tabindex", v.toString())
            Undefined
        })
        defineConfigurableAccessor(proto, "translate", fn("get_translate") { _this, _ ->
            jsGlobal.wrap(resolveElementTranslate(requireDomElement(_this, "translate")))
        }, fn("set_translate") { _this, p ->
            requireDomElement(_this, "translate").setAttribute("translate", if (p.getOrNull(0)?.toBool() == true) "yes" else "no")
            Undefined
        })
        defineConfigurableAccessor(proto, "accessKey", fn("get_accessKey") { _this, _ ->
            jsGlobal.wrap(requireDomElement(_this, "accessKey").getAttribute("accesskey").orEmpty())
        }, fn("set_accessKey") { _this, p ->
            requireDomElement(_this, "accessKey").setAttribute("accesskey", p.getOrNull(0)?.toString().orEmpty())
            Undefined
        })
        defineConfigurableAccessor(proto, "accessKeyLabel", fn("get_accessKeyLabel") { _this, _ ->
            jsGlobal.wrap(computeAccessKeyLabel(requireDomElement(_this, "accessKeyLabel")))
        })
        defineConfigurableAccessor(proto, "spellcheck", fn("get_spellcheck") { _this, _ ->
            jsGlobal.wrap(resolveElementSpellcheck(requireDomElement(_this, "spellcheck")))
        }, fn("set_spellcheck") { _this, p ->
            requireDomElement(_this, "spellcheck").setAttribute("spellcheck", if (p.getOrNull(0)?.toBool() == true) "true" else "false")
            Undefined
        })
        defineConfigurableAccessor(proto, "draggable", fn("get_draggable") { _this, _ ->
            jsGlobal.wrap(resolveElementDraggable(requireDomElement(_this, "draggable")))
        }, fn("set_draggable") { _this, p ->
            requireDomElement(_this, "draggable").setAttribute("draggable", if (p.getOrNull(0)?.toBool() == true) "true" else "false")
            Undefined
        })
        defineConfigurableAccessor(proto, "contentEditable", fn("get_contentEditable") { _this, _ ->
            jsGlobal.wrap(resolveContentEditableString(requireDomElement(_this, "contentEditable")))
        }, fn("set_contentEditable") { _this, p ->
            val el = requireDomElement(_this, "contentEditable")
            when (val norm = p.getOrNull(0)?.toString()?.lowercase().orEmpty()) {
                "true", "" -> el.setAttribute("contenteditable", "true")
                "false" -> el.setAttribute("contenteditable", "false")
                "plaintext-only" -> el.setAttribute("contenteditable", "plaintext-only")
                "inherit" -> el.removeAttribute("contenteditable")
                else -> throw JSError.JavaException("SyntaxError", "Invalid contentEditable value '$norm'")
            }
            Undefined
        })
        defineConfigurableAccessor(proto, "isContentEditable", fn("get_isContentEditable") { _this, _ ->
            jsGlobal.wrap(resolveIsContentEditable(requireDomElement(_this, "isContentEditable")))
        })
    }

    private fun installSvgElementPrototypeProperties(
        svgElemCtor: AbstractFunction,
        svgAnimatedStringCtor: AbstractFunction
    ) {
        val proto = svgElemCtor.prototype() as GenericObject
        val animProto = svgAnimatedStringCtor.prototype() as? GenericObject
        defineConfigurableAccessor(proto, "className", fn("get_svg_className") { _this, _ ->
            val el = requireDomElement(_this, "SVGElement.className")
            GenericObject(animProto, jsGlobal).apply {
                defineConfigurableAccessor(
                    this,
                    "baseVal",
                    fn("get_baseVal") { _, _ -> jsGlobal.wrap(el.className) },
                    fn("set_baseVal") { _, p ->
                        el.className = p.getOrNull(0)?.takeIf { it !== Null }?.toString().orEmpty()
                        Undefined
                    }
                )
                defineConfigurableAccessor(
                    this,
                    "animVal",
                    fn("get_animVal") { _, _ -> jsGlobal.wrap(el.className) }
                )
                setHidden("toString", fn("toString") { _, _ -> jsGlobal.wrap(el.className) })
                setHidden("valueOf", fn("valueOf") { _, _ -> jsGlobal.wrap(el.className) })
            }
        }, jsGlobal.NOOP)
    }

    private fun installGlobalEventHandlers(target: GenericObject) {
        for (handlerName in GLOBAL_EVENT_HANDLERS) {
            defineConfigurableAccessor(
                target = target,
                name = handlerName,
                getter = fn("get_$handlerName") { _this, _ ->
                    val targetKey: Any = unwrapNode(_this) ?: _this
                    val explicit = explicitEventHandlers[targetKey]?.get(handlerName)
                    if (explicit != null) return@fn explicit
                    if (targetKey is WebDomElement) {
                        compiledAttrEventHandlers[targetKey]?.get(handlerName)?.let { return@fn it }
                        val attrCode = targetKey.getAttribute(handlerName)
                        if (attrCode != null) {
                            val compiled = compileInlineEventHandler(handlerName, attrCode)
                            if (compiled != null) {
                                compiledAttrEventHandlers.getOrPut(targetKey) { LinkedHashMap() }[handlerName] = compiled
                                return@fn compiled
                            }
                        }
                    }
                    Null
                },
                setter = fn("set_$handlerName") { _this, p ->
                    val targetKey: Any = unwrapNode(_this) ?: _this
                    val v = p.getOrNull(0)
                    val stored: BaseObject = if (v is BaseFunction) v else Null
                    explicitEventHandlers.getOrPut(targetKey) { LinkedHashMap() }[handlerName] = stored
                    Undefined
                }
            )
        }
    }

    private fun compileInlineEventHandler(handlerName: String, code: String): BaseFunction? {
        if (code.isBlank()) {
            return fn(handlerName) { _, _ -> Undefined }
        }
        return try {
            val wrapped = "(function(event) {\n$code\n})"
            val preprocessed = NjsEs6Preprocessor.preprocess(wrapped)
            val compiled = NjsCompileSync.withLock {
                jsGlobal.compiler?.compile(preprocessed, engine.document.url, false)
            }
            compiled?.exec(jsGlobal, Scope(jsGlobal)) as? BaseFunction
        } catch (t: Throwable) {
            if (NjsEventScheduler.isBudgetExceeded(t)) throw t
            null
        }
    }

    private fun resolveElementTranslate(el: WebDomElement): Boolean {
        var cur: WebDomElement? = el
        while (cur != null) {
            when (cur.getAttribute("translate")?.trim()?.lowercase()) {
                "", "yes" -> return true
                "no" -> return false
            }
            cur = cur.parentElement
        }
        return true
    }

    private fun computeAccessKeyLabel(el: WebDomElement): String {
        val raw = el.getAttribute("accesskey")?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        val firstToken = raw.split(WHITESPACE_SPLIT_REGEX).firstOrNull()?.takeIf { it.isNotEmpty() } ?: return ""
        val keyDisplay = if (firstToken.length == 1) firstToken.uppercase() else firstToken
        val prefix = if (WorkerPlatformServices.backendTarget.isApple) "Ctrl+Option+" else "Alt+Shift+"
        return "$prefix$keyDisplay"
    }

    private fun resolveElementSpellcheck(el: WebDomElement): Boolean {
        var cur: WebDomElement? = el
        while (cur != null) {
            when (cur.getAttribute("spellcheck")?.trim()?.lowercase()) {
                "", "true" -> return true
                "false" -> return false
            }
            cur = cur.parentElement
        }
        return true
    }

    private fun resolveElementDraggable(el: WebDomElement): Boolean {
        return when (el.getAttribute("draggable")?.trim()?.lowercase()) {
            "true" -> true
            "false" -> false
            else -> el.lowerTagName == "a" || el.lowerTagName == "img"
        }
    }

    private fun resolveContentEditableString(el: WebDomElement): String {
        return when (el.getAttribute("contenteditable")?.trim()?.lowercase()) {
            null -> "inherit"
            "", "true" -> "true"
            "false" -> "false"
            "plaintext-only" -> "plaintext-only"
            else -> "inherit"
        }
    }

    private fun resolveIsContentEditable(el: WebDomElement): Boolean {
        val doc = el.ownerDocument ?: engine.document
        if ((docDesignMode[doc] ?: "off") == "on") return true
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

    private fun installParentNodeQueryAndAppendMethods(
        proto: GenericObject,
        requireTarget: (BaseObject?) -> WebDomNode
    ) {
        defineConfigurableAccessor(proto, "children", fn("get_children") { _this, _ ->
            wrapElementList(requireTarget(_this).children)
        })
        defineConfigurableAccessor(proto, "childElementCount", fn("get_childElementCount") { _this, _ ->
            jsGlobal.wrap(requireTarget(_this).childElementCount.toDouble())
        })
        defineConfigurableAccessor(proto, "firstElementChild", fn("get_firstElementChild") { _this, _ ->
            wrapNodeOrNull(requireTarget(_this).firstElementChild)
        })
        defineConfigurableAccessor(proto, "lastElementChild", fn("get_lastElementChild") { _this, _ ->
            wrapNodeOrNull(requireTarget(_this).lastElementChild)
        })
        proto.setHidden("querySelector", fn("querySelector") { _this, p ->
            wrapNodeOrNull(requireTarget(_this).querySelector(p.getOrNull(0)?.toString().orEmpty()))
        })
        proto.setHidden("querySelectorAll", fn("querySelectorAll") { _this, p ->
            wrapElementList(requireTarget(_this).querySelectorAll(p.getOrNull(0)?.toString().orEmpty()))
        })
        proto.setHidden("append", fn("append") { _this, params ->
            val target = requireTarget(_this)
            for (p in params) appendNodeOrText(target, p)
            Undefined
        })
        proto.setHidden("prepend", fn("prepend") { _this, params ->
            val target = requireTarget(_this)
            val first = target.firstChild
            for (p in params) insertNodeOrTextBefore(target, p, first)
            Undefined
        })
    }

    private fun installFragmentPrototypeMethods(fragCtor: AbstractFunction) {
        val proto = fragCtor.prototype() as GenericObject
        proto.setHidden("getElementById", fn("getElementById") { _this, p ->
            wrapNodeOrNull(requireDomFragment(_this).getElementById(p.getOrNull(0)?.toString().orEmpty()))
        })
        installParentNodeQueryAndAppendMethods(proto) { requireDomFragment(it) }
    }

    private fun installDocumentPrototypeMethods(docCtor: AbstractFunction) {
        val proto = docCtor.prototype() as GenericObject
        proto.setHidden("getElementById", fn("getElementById") { _this, p ->
            wrapNodeOrNull(requireDomDocument(_this).getElementById(p.getOrNull(0)?.toString().orEmpty()))
        })
        installParentNodeQueryAndAppendMethods(proto) { requireDomDocument(it) }
    }

    private fun markerCtor(name: String, parent: BaseFunction? = null): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            init {
                if (parent != null) (prototype() as? GenericObject)?.setPrototypeOf(parent.prototype())
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
            override fun name(): String = name
        }

    private fun toKebabCase(camel: String): String = buildString {
        for (c in camel) {
            if (c.isUpperCase()) append('-').append(c.lowercaseChar()) else append(c)
        }
    }

    private fun toCamelCase(kebab: String): String = buildString {
        var upperNext = false
        for (c in kebab) {
            if (c == '-') upperNext = true
            else if (upperNext) { append(c.uppercaseChar()); upperNext = false }
            else append(c)
        }
    }

    private fun defineConfigurableAccessor(
        target: GenericObject,
        name: String,
        getter: BaseFunction,
        setter: BaseFunction? = null
    ) {
        val prop = BaseObject.ExtendedProperty(getter, setter, enumerable = true).apply {
            configurable = true
        }
        target.setProperty(name, prop)
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
