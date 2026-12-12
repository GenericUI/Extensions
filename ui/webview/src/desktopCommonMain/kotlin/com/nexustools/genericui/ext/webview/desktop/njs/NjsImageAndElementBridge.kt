package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.css.WebCssMediaL4Evaluator
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebCssMathEvaluator
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

/**
 * NJS bindings for `Image` (`HTMLImageElement`), `HTMLPictureElement`, `HTMLSourceElement`
 * (`srcset`/`sizes`/`currentSrc`), and `Option` (`HTMLOptionElement`).
 */
class NjsImageAndElementBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine,
    private val registry: NjsDomNodeRegistry,
    private val events: NjsDomEventSystem,
    private val scheduler: NjsEventScheduler
) {
    private val pendingImageLoadElements = LinkedHashSet<WebDomElement>()
    private val pendingDecodePromises = LinkedHashMap<WebDomElement, MutableList<JSPromise.Instance>>()
    private var inAsyncImageLoadTask: Boolean = false

    internal fun clearTransientState() {
        pendingImageLoadElements.clear()
        pendingDecodePromises.clear()
        inAsyncImageLoadTask = false
    }

    internal fun runInAsyncImageLoadTask(block: () -> Unit) {
        val prev = inAsyncImageLoadTask
        inAsyncImageLoadTask = true
        try {
            block()
        } finally {
            inAsyncImageLoadTask = prev
        }
    }

    private fun settlePendingDecodes(el: WebDomElement, succeeded: Boolean) {
        val pending = pendingDecodePromises.remove(el) ?: return
        for (promise in pending) {
            if (succeeded) {
                promise.resolve(Undefined)
            } else {
                promise.reject(jsGlobal.wrap("The source image cannot be decoded."))
            }
        }
    }

    fun install() {
        engine.onImageEvent = { el, type ->
            val decodeOk = type == "load" && el.backingImageBuffer != null
            if (inAsyncImageLoadTask) {
                settlePendingDecodes(el, decodeOk)
                events.dispatchSimpleEvent(el, type, bubbles = false)
            } else {
                scheduler.setTimeout(0.0, "img:$type") {
                    settlePendingDecodes(el, decodeOk)
                    events.dispatchSimpleEvent(el, type, bubbles = false)
                }
            }
        }

        registry.imageBindHook = { el, js -> attachImageApis(el, js) }

        installHtmlImageAndSourcePrototypes()

        val imageCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val img = engine.document.createElement("img")
                params.getOrNull(0)?.takeIf { it !== Undefined }?.toInt()?.let { img.setAttribute("width", it.toString()) }
                params.getOrNull(1)?.takeIf { it !== Undefined }?.toInt()?.let { img.setAttribute("height", it.toString()) }
                return registry.wrapNode(img)
            }
            override fun name(): String = "Image"
        }

        val optionCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val opt = engine.document.createElement("option")
                val textArg = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()
                if (textArg != null) opt.textContent = textArg
                val valueArg = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toString()
                if (valueArg != null) opt.setAttribute("value", valueArg)
                val defaultSelected = params.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }?.toBool() == true
                val selected = params.getOrNull(3)?.takeIf { it !== Undefined && it !== Null }?.toBool()
                if (defaultSelected) opt.setAttribute("selected", "")
                val wrapped = registry.wrapNode(opt)
                if (selected != null) {
                    opt.checked = selected
                }
                return wrapped
            }
            override fun name(): String = "Option"
        }

        val windowObj = jsGlobal.get("window", Scopable.OR_NULL) as? GenericObject
        jsGlobal.setHidden("Image", imageCtor)
        jsGlobal.setHidden("Option", optionCtor)
        windowObj?.setHidden("Image", imageCtor)
        windowObj?.setHidden("Option", optionCtor)
    }

    private fun installHtmlImageAndSourcePrototypes() {
        val imgProto = (jsGlobal.get("HTMLImageElement", Scopable.OR_NULL) as? BaseFunction)?.prototype() as? GenericObject
        if (imgProto != null) {
            defineConfigurableAccessor(imgProto, "srcset", fn("get_srcset") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap("")
                jsGlobal.wrap(el.getAttribute("srcset").orEmpty())
            }, fn("set_srcset") { _this, p ->
                val el = registry.unwrapElement(_this) ?: return@fn Undefined
                setOrRemoveAttr(el, "srcset", p.getOrNull(0))
                onImageMutation(el)
                Undefined
            })
            defineConfigurableAccessor(imgProto, "sizes", fn("get_sizes") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap("")
                jsGlobal.wrap(el.getAttribute("sizes").orEmpty())
            }, fn("set_sizes") { _this, p ->
                val el = registry.unwrapElement(_this) ?: return@fn Undefined
                setOrRemoveAttr(el, "sizes", p.getOrNull(0))
                onImageMutation(el)
                Undefined
            })
            defineConfigurableAccessor(imgProto, "currentSrc", fn("get_currentSrc") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap("")
                jsGlobal.wrap(resolveCurrentImageUrl(el))
            })
            imgProto.setHidden("decode", fn("decode") { _this, _ ->
                val p = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
                val el = registry.unwrapElement(_this)
                if (el == null || el.lowerTagName != "img") {
                    p.reject(jsGlobal.wrap("Illegal invocation"))
                    return@fn p
                }
                if (!hasImageSourceCandidate(el)) {
                    p.reject(jsGlobal.wrap("The source image cannot be decoded."))
                    return@fn p
                }
                if (!el.imageLoadedComplete) {
                    engine.loadImageElementIfNeeded(el)
                }
                if (el.imageLoadedComplete) {
                    if (el.backingImageBuffer != null) {
                        p.resolve(Undefined)
                    } else {
                        p.reject(jsGlobal.wrap("The source image cannot be decoded."))
                    }
                } else {
                    pendingDecodePromises.getOrPut(el) { ArrayList() }.add(p)
                }
                p
            })
        }

        val sourceProto = (jsGlobal.get("HTMLSourceElement", Scopable.OR_NULL) as? BaseFunction)?.prototype() as? GenericObject
        if (sourceProto != null) {
            defineConfigurableAccessor(sourceProto, "src", fn("get_src") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap("")
                val raw = el.getAttribute("src").orEmpty()
                if (raw.isEmpty()) jsGlobal.wrap("")
                else jsGlobal.wrap(engine.resourceLoader.resolveUrl(raw, engine.resolveDocumentBaseUrl(el.ownerDocument?.url ?: engine.document.url)))
            }, fn("set_src") { _this, p ->
                val el = registry.unwrapElement(_this) ?: return@fn Undefined
                setOrRemoveAttr(el, "src", p.getOrNull(0))
                onSourceMutation(el)
                Undefined
            })
            defineConfigurableAccessor(sourceProto, "srcset", fn("get_srcset") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap("")
                jsGlobal.wrap(el.getAttribute("srcset").orEmpty())
            }, fn("set_srcset") { _this, p ->
                val el = registry.unwrapElement(_this) ?: return@fn Undefined
                setOrRemoveAttr(el, "srcset", p.getOrNull(0))
                onSourceMutation(el)
                Undefined
            })
            defineConfigurableAccessor(sourceProto, "sizes", fn("get_sizes") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap("")
                jsGlobal.wrap(el.getAttribute("sizes").orEmpty())
            }, fn("set_sizes") { _this, p ->
                val el = registry.unwrapElement(_this) ?: return@fn Undefined
                setOrRemoveAttr(el, "sizes", p.getOrNull(0))
                onSourceMutation(el)
                Undefined
            })
            defineConfigurableAccessor(sourceProto, "media", fn("get_media") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap("")
                jsGlobal.wrap(el.getAttribute("media").orEmpty())
            }, fn("set_media") { _this, p ->
                val el = registry.unwrapElement(_this) ?: return@fn Undefined
                setOrRemoveAttr(el, "media", p.getOrNull(0))
                onSourceMutation(el)
                Undefined
            })
            defineConfigurableAccessor(sourceProto, "type", fn("get_type") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap("")
                jsGlobal.wrap(el.getAttribute("type").orEmpty())
            }, fn("set_type") { _this, p ->
                val el = registry.unwrapElement(_this) ?: return@fn Undefined
                setOrRemoveAttr(el, "type", p.getOrNull(0))
                onSourceMutation(el)
                Undefined
            })
        }
    }

    private fun setOrRemoveAttr(el: WebDomElement, attrName: String, v: BaseObject?) {
        if (v == null || v === Null || v === Undefined) el.removeAttribute(attrName)
        else el.setAttribute(attrName, v.toString())
    }

    internal fun onSourceMutation(sourceEl: WebDomElement) {
        val parent = sourceEl.parentElement ?: return
        if (parent.lowerTagName == "picture") {
            for (child in parent.children) {
                if (child.lowerTagName == "img") {
                    onImageMutation(child)
                }
            }
        }
    }

    internal fun scheduleImageLoadIfNeeded(el: WebDomElement) {
        if (!el.imageLoadedComplete && hasImageSourceCandidate(el) && pendingImageLoadElements.add(el)) {
            scheduler.setTimeout(0.0, "imgLoad") {
                pendingImageLoadElements.remove(el)
                if (!el.imageLoadedComplete && hasImageSourceCandidate(el)) {
                    runInAsyncImageLoadTask {
                        engine.loadImageElementIfNeeded(el)
                    }
                }
            }
        }
    }

    internal fun onImageMutation(el: WebDomElement) {
        settlePendingDecodes(el, succeeded = false)
        engine.clearLoadedImageRecord(el)
        el.imageLoadedComplete = false
        el.imageNaturalWidth = 0
        el.imageNaturalHeight = 0
        el.backingImageBuffer = null
        el.alienNode?.invalidateBounds()
        engine.session.requestLayoutAndRepaint(el.alienNode?.bounds)
        scheduleImageLoadIfNeeded(el)
    }

    private fun hasImageSourceCandidate(el: WebDomElement): Boolean {
        if (!el.getAttribute("src").isNullOrEmpty() || !el.getAttribute("srcset").isNullOrEmpty()) return true
        val parent = el.parentElement
        return parent != null && parent.lowerTagName == "picture" &&
            parent.children.any { it.lowerTagName == "source" && (!it.getAttribute("srcset").isNullOrEmpty() || !it.getAttribute("src").isNullOrEmpty()) }
    }

    private fun resolveCurrentImageUrl(imgEl: WebDomElement): String {
        val candidate = resolveImageSourceCandidate(imgEl)
        if (candidate.isEmpty()) return ""
        val base = engine.resolveDocumentBaseUrl(imgEl.ownerDocument?.url ?: engine.document.url)
        return engine.resourceLoader.resolveUrl(candidate, base)
    }

    private fun resolveImageSourceCandidate(imgEl: WebDomElement): String {
        val parent = imgEl.parentElement
        if (parent != null && parent.lowerTagName == "picture") {
            for (child in parent.children) {
                if (child === imgEl) break
                if (child.lowerTagName != "source") continue
                val mediaAttr = child.getAttribute("media")?.trim()
                if (!mediaAttr.isNullOrEmpty() &&
                    !WebCssMediaL4Evaluator.matches(mediaAttr, engine.session.viewportWidth, engine.session.viewportHeight)
                ) {
                    continue
                }
                val typeAttr = child.getAttribute("type")?.trim()?.lowercase().orEmpty()
                if (typeAttr.isNotEmpty() && !isSupportedImageMimeType(typeAttr)) {
                    continue
                }
                val sourceSrcset = child.getAttribute("srcset")?.trim()
                if (!sourceSrcset.isNullOrEmpty()) {
                    val chosen = selectFromSrcset(sourceSrcset, child.getAttribute("sizes"))
                    if (!chosen.isNullOrEmpty()) return chosen
                }
                val sourceSrc = child.getAttribute("src")?.trim()
                if (!sourceSrc.isNullOrEmpty()) return sourceSrc
            }
        }
        val imgSrcset = imgEl.getAttribute("srcset")?.trim()
        if (!imgSrcset.isNullOrEmpty()) {
            val chosen = selectFromSrcset(imgSrcset, imgEl.getAttribute("sizes"))
            if (!chosen.isNullOrEmpty()) return chosen
        }
        return imgEl.getAttribute("src")?.trim().orEmpty()
    }

    private fun isSupportedImageMimeType(mime: String): Boolean {
        val clean = mime.substringBefore(';').trim().lowercase()
        return clean in setOf(
            "image/png", "image/jpeg", "image/jpg", "image/webp",
            "image/gif", "image/bmp", "image/svg+xml", "image/x-icon", "image/vnd.microsoft.icon"
        )
    }

    private fun selectFromSrcset(srcset: String, sizesAttr: String?): String? {
        val candidates = ArrayList<Pair<String, Float>>()
        var i = 0
        val len = srcset.length
        while (i < len) {
            while (i < len && (srcset[i].isWhitespace() || srcset[i] == ',')) i++
            if (i >= len) break
            val urlStart = i
            while (i < len && !srcset[i].isWhitespace() && srcset[i] != ',') i++
            var url = srcset.substring(urlStart, i)
            if (url.startsWith("data:", ignoreCase = true) && i < len && srcset[i] == ',') {
                val restEnd = srcset.indexOfAny(charArrayOf(' ', '\t', '\n', '\r'), i).let { if (it < 0) len else it }
                url = srcset.substring(urlStart, restEnd)
                i = restEnd
            }
            while (i < len && srcset[i].isWhitespace()) i++
            var descriptor = ""
            if (i < len && srcset[i] != ',') {
                val descStart = i
                while (i < len && srcset[i] != ',') i++
                descriptor = srcset.substring(descStart, i).trim().lowercase()
            }
            val score = when {
                descriptor.endsWith("x") -> descriptor.dropLast(1).toFloatOrNull() ?: 1f
                descriptor.endsWith("w") -> {
                    val wPx = descriptor.dropLast(1).toFloatOrNull() ?: engine.session.viewportWidth.toFloat()
                    val targetW = resolveSizesTargetWidthPx(sizesAttr)
                    wPx / targetW.coerceAtLeast(1f)
                }
                else -> 1f
            }
            if (url.isNotEmpty()) candidates.add(url to score)
        }
        if (candidates.isEmpty()) return null
        val exactOrLarger = candidates.filter { it.second >= 0.99f }.minByOrNull { it.second }
        return (exactOrLarger ?: candidates.maxByOrNull { it.second })?.first
    }

    private fun resolveSizesTargetWidthPx(sizesAttr: String?): Float {
        val vw = engine.session.viewportWidth.toFloat().coerceAtLeast(1f)
        val vh = engine.session.viewportHeight.toFloat().coerceAtLeast(1f)
        val raw = sizesAttr?.trim()?.takeIf { it.isNotEmpty() } ?: return vw
        for (part in raw.split(',')) {
            val trimmed = part.trim()
            val lastSpace = trimmed.lastIndexOfAny(charArrayOf(' ', '\t'))
            if (lastSpace > 0 && trimmed.startsWith("(")) {
                val cond = trimmed.substring(0, lastSpace).trim()
                val lenStr = trimmed.substring(lastSpace + 1).trim()
                if (WebCssMediaL4Evaluator.matches(cond, engine.session.viewportWidth, engine.session.viewportHeight, engine.prefersDarkColorScheme)) {
                    WebCssMathEvaluator.evaluateLengthPx(lenStr, 16f, 16f, vw, vw, vh)?.let {
                        return it.coerceAtLeast(1f)
                    }
                }
            } else if (!trimmed.startsWith("(")) {
                WebCssMathEvaluator.evaluateLengthPx(trimmed, 16f, 16f, vw, vw, vh)?.let {
                    return it.coerceAtLeast(1f)
                }
            }
        }
        return vw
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

    private fun attachImageApis(el: WebDomElement, js: GenericObject) {
        js.defineProperty("src", fn("get_src") { _, _ ->
            val raw = el.getAttribute("src").orEmpty()
            if (raw.isEmpty()) jsGlobal.wrap("") else jsGlobal.wrap(engine.resourceLoader.resolveUrl(raw, engine.resolveDocumentBaseUrl(el.ownerDocument?.url ?: engine.document.url)))
        }, fn("set_src") { _, p ->
            setOrRemoveAttr(el, "src", p.getOrNull(0))
            onImageMutation(el)
            Undefined
        })
        js.defineProperty("srcset", fn("get_srcset") { _, _ ->
            jsGlobal.wrap(el.getAttribute("srcset").orEmpty())
        }, fn("set_srcset") { _, p ->
            setOrRemoveAttr(el, "srcset", p.getOrNull(0))
            onImageMutation(el)
            Undefined
        })
        js.defineProperty("sizes", fn("get_sizes") { _, _ ->
            jsGlobal.wrap(el.getAttribute("sizes").orEmpty())
        }, fn("set_sizes") { _, p ->
            setOrRemoveAttr(el, "sizes", p.getOrNull(0))
            onImageMutation(el)
            Undefined
        })
        js.defineProperty("currentSrc", fn("get_currentSrc") { _, _ ->
            jsGlobal.wrap(resolveCurrentImageUrl(el))
        }, jsGlobal.NOOP)
        js.defineProperty("alt", fn("get_alt") { _, _ -> jsGlobal.wrap(el.getAttribute("alt").orEmpty()) },
            fn("set_alt") { _, p -> el.setAttribute("alt", p.getOrNull(0)?.toString().orEmpty()); Undefined })
        js.defineProperty("complete", fn("get_complete") { _, _ ->
            if (!el.imageLoadedComplete && hasImageSourceCandidate(el)) {
                engine.loadImageElementIfNeeded(el)
            }
            jsGlobal.wrap(el.imageLoadedComplete)
        }, jsGlobal.NOOP)
        js.defineProperty("naturalWidth", fn("get_nw") { _, _ ->
            if (!el.imageLoadedComplete && hasImageSourceCandidate(el)) engine.loadImageElementIfNeeded(el)
            jsGlobal.wrap(el.imageNaturalWidth.toDouble())
        }, jsGlobal.NOOP)
        js.defineProperty("naturalHeight", fn("get_nh") { _, _ ->
            if (!el.imageLoadedComplete && hasImageSourceCandidate(el)) engine.loadImageElementIfNeeded(el)
            jsGlobal.wrap(el.imageNaturalHeight.toDouble())
        }, jsGlobal.NOOP)
        js.defineProperty("width", fn("get_w") { _, _ ->
            val attrW = el.getAttribute("width")?.toIntOrNull() ?: el.imageNaturalWidth
            jsGlobal.wrap(attrW.toDouble())
        }, fn("set_w") { _, p -> el.setAttribute("width", p.getOrNull(0)?.toInt().toString()); Undefined })
        js.defineProperty("height", fn("get_h") { _, _ ->
            val attrH = el.getAttribute("height")?.toIntOrNull() ?: el.imageNaturalHeight
            jsGlobal.wrap(attrH.toDouble())
        }, fn("set_h") { _, p -> el.setAttribute("height", p.getOrNull(0)?.toInt().toString()); Undefined })
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
