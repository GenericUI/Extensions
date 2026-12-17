package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.webview.desktop.css.WebCssMediaL4Evaluator
import com.nexustools.genericui.ext.webview.desktop.dom.WebCssStyleSheetModel
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomShadowRoot
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSBoolean
import com.nexustools.njs.runtime.JSNumber
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Or
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Installs CSSOM (`window.getComputedStyle`, `document.styleSheets`, `CSSStyleSheet.insertRule/deleteRule`,
 * `matchMedia`), Geometry (`getBoundingClientRect`, `getClientRects`, `offset*`, `client*`, `scroll*`,
 * `scrollIntoView`), and CSS transition / `@keyframes` interpolation + `transitionend` dispatching.
 */
class NjsCssomAndGeometryBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine,
    private val registry: NjsDomNodeRegistry,
    private val events: NjsDomEventSystem,
    private val windowObj: GenericObject
) {
    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val NUMBER_UNIT_REGEX = Regex("^(-?\\d+(?:\\.\\d+)?)(px|em|rem|%|deg)?$", RegexOption.IGNORE_CASE)
        private val DURATION_TOKEN_REGEX = Regex("([0-9.]+m?s)", RegexOption.IGNORE_CASE)
        private val LAYOUT_DEPENDENT_COMPUTED_PROPS = setOf(
            "width", "height", "min-width", "max-width", "min-height", "max-height",
            "top", "right", "bottom", "left", "inset",
            "inset-block", "inset-inline", "inset-block-start", "inset-block-end",
            "inset-inline-start", "inset-inline-end",
            "margin", "margin-top", "margin-right", "margin-bottom", "margin-left",
            "padding", "padding-top", "padding-right", "padding-bottom", "padding-left",
            "flex-basis", "gap", "row-gap", "column-gap",
            "grid-template-columns", "grid-template-rows",
            "transform-origin", "perspective-origin", "border-radius"
        )
    }

    private data class ActiveTransition(
        val element: WebDomElement,
        val property: String,
        val durationMs: Float,
        var elapsedMs: Float = 0f
    )

    private data class ActiveAnimation(
        val key: String,
        val name: String,
        val durationMs: Float,
        val fillMode: String,
        val iterationCount: Float,
        var elapsedMs: Float = 0f
    )

    private data class TrackedMediaQueryList(
        val query: String,
        val jsObject: GenericObject,
        var lastMatches: Boolean,
        val legacyListeners: MutableList<BaseFunction> = ArrayList(),
        var onChangeHandler: BaseObject = Null
    )

    private val sheetWrappers = LinkedHashMap<WebCssStyleSheetModel, GenericObject>()
    private val jsToSheetModel = LinkedHashMap<BaseObject, WebCssStyleSheetModel>()
    private val activeTransitions = ArrayList<ActiveTransition>()
    private val activeAnimations = LinkedHashMap<WebDomElement, ActiveAnimation>()
    private val completedAnimations = LinkedHashMap<WebDomElement, String>()
    private val activeMediaQueryLists = ArrayList<TrackedMediaQueryList>()

    fun hasActiveAnimations(): Boolean = activeTransitions.isNotEmpty() || activeAnimations.isNotEmpty()

    fun install() {
        registry.geometryBindHook = null
        installPrototypeGeometryApis()
        registry.documentCssomBindHook = { doc, docJs -> attachDocumentStyleSheets(doc, docJs) }
        registry.shadowCssomBindHook = { sr, srJs -> attachShadowStyleSheets(sr, srJs) }

        val styleSheetCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
            override fun name(): String = "StyleSheet"
        }
        val cssStyleSheetCtor = object : AbstractFunction(jsGlobal) {
            init {
                (prototype() as? GenericObject)?.setPrototypeOf(styleSheetCtor.prototype())
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                val model = WebCssStyleSheetModel(ownerNode = null, initialCss = "")
                return wrapStyleSheet(model)
            }
            override fun construct(vararg params: BaseObject): BaseObject = call(Undefined, *params)
            override fun name(): String = "CSSStyleSheet"
        }
        windowObj.setHidden("StyleSheet", styleSheetCtor)
        jsGlobal.setHidden("StyleSheet", styleSheetCtor)
        windowObj.setHidden("CSSStyleSheet", cssStyleSheetCtor)
        jsGlobal.setHidden("CSSStyleSheet", cssStyleSheetCtor)
        for (cssName in listOf("CSSStyleDeclaration", "CSSRule", "StyleSheetList")) {
            val c = object : AbstractFunction(jsGlobal) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
                override fun name(): String = cssName
            }
            windowObj.setHidden(cssName, c)
            jsGlobal.setHidden(cssName, c)
        }
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        val mediaQueryListCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
            override fun name(): String = "MediaQueryList"
        }
        windowObj.setHidden("MediaQueryList", mediaQueryListCtor)
        jsGlobal.setHidden("MediaQueryList", mediaQueryListCtor)

        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction
        val mediaQueryListEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventCtor != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventCtor.prototype())
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val evtType = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val initDict = params.getOrNull(1)
                val baseEvt = (eventCtor?.construct(jsGlobal.wrap(evtType)) as? GenericObject) ?: GenericObject(this, jsGlobal)
                baseEvt.setPrototypeOf(this.prototype())
                val mediaVal = initDict?.get("media", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val matchesVal = initDict?.get("matches", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
                baseEvt.set("media", jsGlobal.wrap(mediaVal))
                baseEvt.set("matches", jsGlobal.wrap(matchesVal))
                return baseEvt
            }
            override fun name(): String = "MediaQueryListEvent"
        }
        windowObj.setHidden("MediaQueryListEvent", mediaQueryListEventCtor)
        jsGlobal.setHidden("MediaQueryListEvent", mediaQueryListEventCtor)
        installGeometryAndWebAnimationCtors()

        windowObj.setHidden("getComputedStyle", fn("getComputedStyle") { _, params ->
            val el = registry.unwrapElement(params.getOrNull(0)) ?: return@fn GenericObject(jsGlobal)
            val pseudo = params.getOrNull(1)?.takeIf { it !== Null && it !== Undefined }?.toString()
            buildComputedStyleDeclaration(el, pseudo)
        })

        windowObj.setHidden("matchMedia", fn("matchMedia") { _, params ->
            val query = params.getOrNull(0)?.toString().orEmpty()
            val initialMatches = evaluateMediaQuery(query, engine.session.viewportWidth, engine.session.viewportHeight)
            val mqlObj = GenericObject(mediaQueryListCtor, jsGlobal)
            events.attachEventTargetMethods(mqlObj, mqlObj)
            val tracked = TrackedMediaQueryList(
                query = query,
                jsObject = mqlObj,
                lastMatches = initialMatches
            )
            activeMediaQueryLists.add(tracked)

            mqlObj.defineProperty("media", fn("get_media") { _, _ -> jsGlobal.wrap(query) }, jsGlobal.NOOP)
            mqlObj.defineProperty("matches", fn("get_matches") { _, _ ->
                val cur = evaluateMediaQuery(query, engine.session.viewportWidth, engine.session.viewportHeight)
                tracked.lastMatches = cur
                jsGlobal.wrap(cur)
            }, jsGlobal.NOOP)
            mqlObj.defineProperty(
                "onchange",
                fn("get_onchange") { _, _ -> tracked.onChangeHandler },
                fn("set_onchange") { _, p ->
                    val h = p.getOrNull(0) ?: Null
                    tracked.onChangeHandler = if (h is BaseFunction) h else Null
                    Undefined
                }
            )
            mqlObj.setHidden("addListener", fn("addListener") { _, p ->
                val cb = p.getOrNull(0) as? BaseFunction
                if (cb != null && tracked.legacyListeners.none { it === cb }) {
                    tracked.legacyListeners.add(cb)
                }
                Undefined
            })
            mqlObj.setHidden("removeListener", fn("removeListener") { _, p ->
                val cb = p.getOrNull(0) as? BaseFunction
                if (cb != null) {
                    tracked.legacyListeners.removeAll { it === cb }
                }
                Undefined
            })
            mqlObj
        })
    }

    fun clearTransientState() {
        sheetWrappers.clear()
        jsToSheetModel.clear()
        activeTransitions.clear()
        activeAnimations.clear()
        completedAnimations.clear()
        activeMediaQueryLists.clear()
    }

    fun resetStylesheets() {
        sheetWrappers.clear()
        jsToSheetModel.clear()
        activeTransitions.clear()
        activeAnimations.clear()
        completedAnimations.clear()
        activeMediaQueryLists.clear()
    }

    fun notifyMediaQueryChange() {
        if (activeMediaQueryLists.isEmpty()) return
        val vw = engine.session.viewportWidth
        val vh = engine.session.viewportHeight
        val snapshot = activeMediaQueryLists.toList()
        for (tracked in snapshot) {
            val nowMatches = evaluateMediaQuery(tracked.query, vw, vh)
            if (nowMatches == tracked.lastMatches) continue
            tracked.lastMatches = nowMatches
            events.dispatchSimpleEvent(
                targetKey = tracked.jsObject,
                type = "change",
                bubbles = false,
                cancelable = false,
                extraProps = { evt ->
                    evt.set("media", jsGlobal.wrap(tracked.query))
                    evt.set("matches", jsGlobal.wrap(nowMatches))
                }
            )
            for (legacyCb in tracked.legacyListeners.toList()) {
                legacyCb.call(tracked.jsObject, tracked.jsObject)
            }
        }
    }

    fun stepTransitionsAndKeyframes(deltaMs: Float) {
        val dt = deltaMs.coerceAtLeast(0f)
        if (activeTransitions.isNotEmpty()) {
            val completed = ArrayList<ActiveTransition>()
            for (tr in activeTransitions) {
                tr.elapsedMs += dt
                if (tr.elapsedMs >= tr.durationMs) {
                    completed.add(tr)
                }
            }
            if (completed.isNotEmpty()) {
                activeTransitions.removeAll(completed.toSet())
                for (tr in completed) {
                    events.dispatchSimpleEvent(
                        targetKey = tr.element,
                        type = "transitionend",
                        bubbles = true,
                        cancelable = false,
                        extraProps = { evt ->
                            evt.set("propertyName", jsGlobal.wrap(tr.property))
                            evt.set("elapsedTime", jsGlobal.wrap((tr.durationMs / 1000.0)))
                        }
                    )
                }
            }
        }
        stepCssKeyframeAnimations(dt)
    }

    private fun stepCssKeyframeAnimations(dt: Float) {
        if (!engine.cssResolver.hasAnyKeyframes() && activeAnimations.isEmpty()) return
        val docRoot = engine.document.documentElement ?: return
        var anyDomStyleChanged = false
        val finishedEvents = ArrayList<Pair<WebDomElement, ActiveAnimation>>()

        fun resolveAnimationSpec(el: WebDomElement): ActiveAnimation? {
            val resolved = engine.cssResolver.resolveElementStyle(
                el,
                engine.session.viewportWidth,
                engine.session.viewportHeight
            )
            val st = resolved.mergedStyle
            val extra = resolved.resolvedExtraProperties
            val hasAnyAnim = !st.animationNames.isNullOrEmpty() ||
                !st.animations.isNullOrEmpty() ||
                extra.containsKey("animation-name") ||
                extra.containsKey("animation")
            if (!hasAnyAnim) return null
            val style = engine.cssResolver.resolveComputedMap(el, engine.session.viewportWidth, engine.session.viewportHeight)
            val explicitName = style["animation-name"]?.trim()?.takeIf { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }
            val shorthand = style["animation"]?.trim()?.takeIf { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }
            val animName = explicitName ?: shorthand?.let { extractKeyframeNameFromShorthand(it) } ?: return null
            if (engine.cssResolver.getKeyframeStops(animName) == null) return null

            val durRaw = style["animation-duration"] ?: shorthand?.let { extractDurationToken(it) } ?: "0s"
            val durMs = (parseDurationMs(durRaw) ?: 0f).coerceAtLeast(0f)
            val fill = (style["animation-fill-mode"] ?: shorthand?.let { extractFillModeToken(it) } ?: "none").trim().lowercase()
            val iterRaw = style["animation-iteration-count"]?.trim()?.lowercase()
            val iter = when {
                iterRaw == "infinite" || (explicitName == null && shorthand?.lowercase()?.contains("infinite") == true) -> Float.POSITIVE_INFINITY
                iterRaw != null -> iterRaw.toFloatOrNull()?.coerceAtLeast(0f) ?: 1f
                else -> 1f
            }
            return ActiveAnimation(
                key = "$animName|$durMs|$fill|$iter",
                name = animName,
                durationMs = durMs,
                fillMode = fill,
                iterationCount = iter
            )
        }

        val visited = HashSet<WebDomElement>()
        fun walk(node: com.nexustools.genericui.ext.webview.desktop.dom.WebDomNode) {
            if (node is WebDomElement) {
                visited.add(node)
                val spec = resolveAnimationSpec(node)
                if (spec == null) {
                    if (activeAnimations.remove(node) != null || completedAnimations.remove(node) != null || node.animatedStyleOverrides.isNotEmpty()) {
                        node.animatedStyleOverrides.clear()
                        node.invalidateResolvedStyleSubtree()
                        anyDomStyleChanged = true
                    }
                } else if (completedAnimations[node] != spec.key) {
                    val stops = engine.cssResolver.getKeyframeStops(spec.name).orEmpty().sortedBy { it.offsetFraction }
                    if (stops.isNotEmpty()) {
                        val active = activeAnimations[node]?.takeIf { it.key == spec.key }
                            ?: spec.also { activeAnimations[node] = it }
                        active.elapsedMs += dt
                        val totalDur = if (active.iterationCount.isInfinite()) Float.POSITIVE_INFINITY else active.durationMs * active.iterationCount
                        if (active.durationMs <= 0f || active.elapsedMs >= totalDur) {
                            activeAnimations.remove(node)
                            completedAnimations[node] = active.key
                            if (active.fillMode == "forwards" || active.fillMode == "both") {
                                val finalProps = interpolateKeyframeStops(stops, 1f)
                                if (node.animatedStyleOverrides != finalProps) {
                                    node.animatedStyleOverrides.clear()
                                    node.animatedStyleOverrides.putAll(finalProps)
                                    node.invalidateResolvedStyleSubtree()
                                    anyDomStyleChanged = true
                                }
                            } else if (node.animatedStyleOverrides.isNotEmpty()) {
                                node.animatedStyleOverrides.clear()
                                node.invalidateResolvedStyleSubtree()
                                anyDomStyleChanged = true
                            }
                            finishedEvents.add(node to active)
                        } else {
                            val cycleProgress = (active.elapsedMs / active.durationMs) % 1f
                            val props = interpolateKeyframeStops(stops, cycleProgress)
                            if (node.animatedStyleOverrides != props) {
                                node.animatedStyleOverrides.clear()
                                node.animatedStyleOverrides.putAll(props)
                                node.invalidateResolvedStyleSubtree()
                                anyDomStyleChanged = true
                            }
                        }
                    }
                }
            }
            for (c in node.childNodes) walk(c)
        }
        walk(docRoot)

        activeAnimations.keys.toList().filter { it !in visited }.forEach { orphan ->
            activeAnimations.remove(orphan)
            orphan.animatedStyleOverrides.clear()
            orphan.invalidateResolvedStyleSubtree()
            anyDomStyleChanged = true
        }
        completedAnimations.keys.toList().filter { it !in visited }.forEach { orphan ->
            completedAnimations.remove(orphan)
        }

        if (anyDomStyleChanged) {
            engine.markDomTreeDirty()
        }
        for ((el, anim) in finishedEvents) {
            events.dispatchSimpleEvent(
                targetKey = el,
                type = "animationend",
                bubbles = true,
                cancelable = false,
                extraProps = { evt ->
                    evt.set("animationName", jsGlobal.wrap(anim.name))
                    evt.set("elapsedTime", jsGlobal.wrap((anim.durationMs / 1000.0)))
                }
            )
        }
    }

    private fun extractKeyframeNameFromShorthand(shorthand: String): String? {
        val ignored = setOf(
            "none", "normal", "reverse", "alternate", "alternate-reverse",
            "forwards", "backwards", "both", "infinite", "running", "paused",
            "linear", "ease", "ease-in", "ease-out", "ease-in-out", "step-start", "step-end"
        )
        val tokens = shorthand.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        for (tok in tokens.reversed()) {
            val lower = tok.lowercase()
            if (lower in ignored) continue
            if (lower.endsWith("ms") || lower.endsWith("s")) {
                val num = lower.removeSuffix("ms").removeSuffix("s").toFloatOrNull()
                if (num != null) continue
            }
            if (lower.startsWith("cubic-bezier(") || lower.startsWith("steps(")) continue
            if (lower.toFloatOrNull() != null) continue
            if (engine.cssResolver.getKeyframeStops(tok) != null) return tok
        }
        return null
    }

    private fun extractFillModeToken(shorthand: String): String? {
        for (tok in shorthand.split(WHITESPACE_REGEX)) {
            when (tok.lowercase()) {
                "forwards", "backwards", "both", "none" -> return tok.lowercase()
            }
        }
        return null
    }

    private fun interpolateKeyframeStops(
        stops: List<com.nexustools.genericui.ext.webview.desktop.engine.WebCssCascadeResolver.KeyframeStop>,
        progress: Float
    ): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val p = progress.coerceIn(0f, 1f)
        if (stops.isEmpty()) return out
        if (stops.size == 1 || p >= stops.last().offsetFraction) {
            out.putAll(stops.last().declarations)
            return out
        }
        if (p <= stops.first().offsetFraction) {
            out.putAll(stops.first().declarations)
            return out
        }
        val allProps = LinkedHashSet<String>()
        for (s in stops) allProps.addAll(s.declarations.keys)
        for (prop in allProps) {
            val propStops = stops.filter { it.declarations.containsKey(prop) }
            if (propStops.isEmpty()) continue
            var prev = propStops.first()
            var next = propStops.last()
            for (i in 0 until propStops.size - 1) {
                if (p >= propStops[i].offsetFraction && p <= propStops[i + 1].offsetFraction) {
                    prev = propStops[i]
                    next = propStops[i + 1]
                    break
                }
            }
            val span = (next.offsetFraction - prev.offsetFraction)
            val localT = if (span <= 1e-6f) 1f else ((p - prev.offsetFraction) / span).coerceIn(0f, 1f)
            val a = prev.declarations[prop].orEmpty()
            val b = next.declarations[prop].orEmpty()
            out[prop] = interpolateCssPropertyValue(a, b, localT)
        }
        return out
    }

    private fun interpolateCssPropertyValue(a: String, b: String, t: Float): String {
        if (t <= 0f) return a
        if (t >= 1f) return b
        val mA = NUMBER_UNIT_REGEX.matchEntire(a.trim())
        val mB = NUMBER_UNIT_REGEX.matchEntire(b.trim())
        if (mA != null && mB != null && mA.groupValues[2].equals(mB.groupValues[2], ignoreCase = true)) {
            val vA = mA.groupValues[1].toDoubleOrNull()
            val vB = mB.groupValues[1].toDoubleOrNull()
            if (vA != null && vB != null) {
                val interp = vA + (vB - vA) * t
                val unit = mA.groupValues[2]
                val formatted = if (unit.isNotEmpty() || interp % 1.0 == 0.0) {
                    ((interp * 100.0).roundToInt() / 100.0).toString().removeSuffix(".0")
                } else {
                    interp.toString()
                }
                return "$formatted$unit"
            }
        }
        val cA = com.nexustools.genericui.style.color.RgbaColor.fromCss(a.trim())
        val cB = com.nexustools.genericui.style.color.RgbaColor.fromCss(b.trim())
        if (cA != null && cB != null) {
            val r = (cA.r + (cB.r - cA.r) * t).roundToInt().coerceIn(0, 255)
            val g = (cA.g + (cB.g - cA.g) * t).roundToInt().coerceIn(0, 255)
            val bl = (cA.b + (cB.b - cA.b) * t).roundToInt().coerceIn(0, 255)
            return "rgb($r, $g, $bl)"
        }
        return if (t < 0.5f) a else b
    }

    fun trackTransitionStartIfConfigured(el: WebDomElement, property: String) {
        val styleMap = engine.getComputedStyleMap(el, requireLayout = false)
        val transProp = styleMap["transition-property"] ?: styleMap["transition"] ?: return
        val durStr = styleMap["transition-duration"] ?: extractDurationToken(transProp) ?: return
        val durMs = parseDurationMs(durStr) ?: return
        if (durMs <= 0f) return
        val propMatch = transProp.contains("all", ignoreCase = true) || transProp.contains(property, ignoreCase = true)
        if (!propMatch) return
        activeTransitions.add(ActiveTransition(el, property, durMs))
    }

    private fun attachDocumentStyleSheets(doc: WebDomDocument, docJs: GenericObject) {
        docJs.defineProperty("styleSheets", fn("get_styleSheets") { _, _ ->
            engine.ensureStylesheetsSynced()
            val wrapped = doc.styleSheets.map { wrapStyleSheet(it) as BaseObject? }.toTypedArray()
            GenericArray(jsGlobal, jsGlobal.Array, wrapped)
        }, jsGlobal.NOOP)
        docJs.defineProperty("adoptedStyleSheets", fn("get_adoptedStyleSheets") { _, _ ->
            val wrapped = doc.adoptedStyleSheets.map { wrapStyleSheet(it) as BaseObject? }.toTypedArray()
            GenericArray(jsGlobal, jsGlobal.Array, wrapped)
        }, fn("set_adoptedStyleSheets") { _, p ->
            doc.adoptedStyleSheets.clear()
            val arr = p.getOrNull(0) as? AbstractArray<*>
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    jsToSheetModel[arr.get(i)]?.let { doc.adoptedStyleSheets.add(it) }
                }
            }
            engine.markStyleAndDomDirty()
            Undefined
        })
    }

    private fun attachShadowStyleSheets(sr: WebDomShadowRoot, srJs: GenericObject) {
        srJs.defineProperty("adoptedStyleSheets", fn("get_adoptedStyleSheets") { _, _ ->
            val wrapped = sr.adoptedStyleSheets.map { wrapStyleSheet(it) as BaseObject? }.toTypedArray()
            GenericArray(jsGlobal, jsGlobal.Array, wrapped)
        }, fn("set_adoptedStyleSheets") { _, p ->
            sr.adoptedStyleSheets.clear()
            val arr = p.getOrNull(0) as? AbstractArray<*>
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    jsToSheetModel[arr.get(i)]?.let { sr.adoptedStyleSheets.add(it) }
                }
            }
            engine.markStyleAndDomDirty()
            Undefined
        })
    }

    private fun wrapStyleSheet(model: WebCssStyleSheetModel): GenericObject {
        sheetWrappers[model]?.let { return it }
        val js = GenericObject(jsGlobal)
        sheetWrappers[model] = js
        jsToSheetModel[js] = model

        js.defineProperty("href", fn("get_href") { _, _ ->
            model.href?.let { jsGlobal.wrap(it) } ?: Null
        }, jsGlobal.NOOP)
        js.defineProperty("ownerNode", fn("get_ownerNode") { _, _ ->
            registry.wrapNodeOrNull(model.ownerNode)
        }, jsGlobal.NOOP)
        js.defineProperty("disabled", fn("get_disabled") { _, _ -> jsGlobal.wrap(model.disabled) },
            fn("set_disabled") { _, p -> model.disabled = p.getOrNull(0)?.toBool() ?: false; Undefined })

        val rulesGetter = fn("get_cssRules") { _, _ ->
            val items = model.rules.map { ruleTxt ->
                GenericObject(jsGlobal).apply {
                    set("cssText", jsGlobal.wrap(ruleTxt))
                    val selectorPart = ruleTxt.substringBefore('{').trim()
                    set("selectorText", jsGlobal.wrap(selectorPart))
                } as BaseObject?
            }.toTypedArray()
            GenericArray(jsGlobal, jsGlobal.Array, items)
        }
        js.defineProperty("cssRules", rulesGetter, jsGlobal.NOOP)
        js.defineProperty("rules", rulesGetter, jsGlobal.NOOP)

        js.setHidden("insertRule", fn("insertRule") { _, p ->
            val ruleText = p.getOrNull(0)?.toString().orEmpty()
            val idx = p.getOrNull(1)?.takeIf { it !== Undefined }?.toInt() ?: 0
            val inserted = model.insertRule(ruleText, idx)
            engine.markStyleAndDomDirty()
            jsGlobal.wrap(inserted.toDouble())
        })
        js.setHidden("deleteRule", fn("deleteRule") { _, p ->
            val idx = p.getOrNull(0)?.toInt() ?: 0
            model.deleteRule(idx)
            engine.markStyleAndDomDirty()
            Undefined
        })
        js.setHidden("replaceSync", fn("replaceSync") { _, p ->
            val cssText = p.getOrNull(0)?.toString().orEmpty()
            model.replaceCss(cssText)
            engine.markStyleAndDomDirty()
            Undefined
        })
        js.setHidden("replace", fn("replace") { _, p ->
            val cssText = p.getOrNull(0)?.toString().orEmpty()
            model.replaceCss(cssText)
            engine.markStyleAndDomDirty()
            JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(js) }
        })
        return js
    }

    private fun buildComputedStyleDeclaration(el: WebDomElement, pseudo: String?): GenericObject {
        var cachedMap: Map<String, String>? = null
        var cachedHasLayout = false
        var cachedLayoutRev = -1L
        var cachedResolvedRef: Any? = null
        var cachedInlineRev = -1L
        var cachedSheetEpoch = -1L

        fun mapForProperty(cssKey: String): Map<String, String> {
            if (engine.isStylesheetDirty()) {
                engine.ensureStylesheetsSynced()
            }
            val needsLayout = el.isConnected &&
                (cssKey in LAYOUT_DEPENDENT_COMPUTED_PROPS || engine.cssResolver.hasAnyContainerQueries())
            val curSheetEpoch = engine.cssResolver.sheetEpoch
            val curInlineRev = el.inlineStyleRevision
            val curResolvedRef = el.cachedResolvedElementStyle
            val curLayoutRev = engine.layoutSyncRevision
            val styleChanged = cachedMap == null ||
                cachedSheetEpoch != curSheetEpoch ||
                cachedInlineRev != curInlineRev ||
                curResolvedRef == null ||
                cachedResolvedRef !== curResolvedRef
            val layoutNeededAndStale = needsLayout &&
                (!cachedHasLayout || engine.isLayoutStateDirty() || cachedLayoutRev != curLayoutRev)
            if (styleChanged || layoutNeededAndStale) {
                val nextMap = engine.getComputedStyleMap(el, pseudo, requireLayout = needsLayout)
                cachedMap = nextMap
                cachedHasLayout = needsLayout || !engine.isLayoutStateDirty()
                cachedLayoutRev = engine.layoutSyncRevision
                cachedResolvedRef = el.cachedResolvedElementStyle
                cachedInlineRev = el.inlineStyleRevision
                cachedSheetEpoch = engine.cssResolver.sheetEpoch
            }
            return cachedMap
        }

        return object : GenericObject(jsGlobal) {
            init {
                setHidden("getPropertyValue", fn("getPropertyValue") { _, p ->
                    val propName = normalizeCssName(p.getOrNull(0)?.toString().orEmpty())
                    jsGlobal.wrap(mapForProperty(propName)[propName].orEmpty())
                })
                setHidden("getPropertyPriority", fn("getPropertyPriority") { _, _ -> jsGlobal.wrap("") })
            }

            override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                super.get(key, _this, Scopable.OR_NULL)?.let { return it }
                val cssKey = normalizeCssName(key)
                return jsGlobal.wrap(mapForProperty(cssKey)[cssKey].orEmpty())
            }
        }
    }

    private fun definePrototypeAccessor(
        proto: GenericObject,
        name: String,
        getter: BaseFunction,
        setter: BaseFunction? = null
    ) {
        val prop = BaseObject.ExtendedProperty(getter, setter, enumerable = true).apply {
            configurable = true
        }
        proto.setProperty(name, prop)
    }

    private fun installPrototypeGeometryApis() {
        val elemProto = (jsGlobal.get("Element", Scopable.OR_NULL) as? BaseFunction)?.prototype() as? GenericObject
        val htmlElemProto = (jsGlobal.get("HTMLElement", Scopable.OR_NULL) as? BaseFunction)?.prototype() as? GenericObject

        if (htmlElemProto != null) {
            definePrototypeAccessor(htmlElemProto, "offsetWidth", fn("get_offsetWidth") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap(0.0)
                if (!el.isConnected) return@fn jsGlobal.wrap(0.0)
                engine.ensureLayoutSynced()
                jsGlobal.wrap(el.cachedLayoutWidth.roundToInt().toDouble())
            }, jsGlobal.NOOP)
            definePrototypeAccessor(htmlElemProto, "offsetHeight", fn("get_offsetHeight") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap(0.0)
                if (!el.isConnected) return@fn jsGlobal.wrap(0.0)
                engine.ensureLayoutSynced()
                jsGlobal.wrap(el.cachedLayoutHeight.roundToInt().toDouble())
            }, jsGlobal.NOOP)
            definePrototypeAccessor(htmlElemProto, "offsetLeft", fn("get_offsetLeft") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap(0.0)
                if (!el.isConnected) return@fn jsGlobal.wrap(0.0)
                engine.ensureLayoutSynced()
                val pX = el.parentElement?.cachedLayoutX ?: 0.0
                jsGlobal.wrap((el.cachedLayoutX - pX).roundToInt().toDouble())
            }, jsGlobal.NOOP)
            definePrototypeAccessor(htmlElemProto, "offsetTop", fn("get_offsetTop") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap(0.0)
                if (!el.isConnected) return@fn jsGlobal.wrap(0.0)
                engine.ensureLayoutSynced()
                val pY = el.parentElement?.cachedLayoutY ?: 0.0
                jsGlobal.wrap((el.cachedLayoutY - pY).roundToInt().toDouble())
            }, jsGlobal.NOOP)
            definePrototypeAccessor(htmlElemProto, "offsetParent", fn("get_offsetParent") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn Null
                if (!el.isConnected) return@fn Null
                engine.ensureLayoutSynced()
                val style = engine.getComputedStyleMap(el, requireLayout = false)
                if (style["display"] == "none" || style["position"] == "fixed") Null
                else registry.wrapNodeOrNull(el.parentElement ?: el.ownerDocument?.body)
            }, jsGlobal.NOOP)
        }

        if (elemProto != null) {
            elemProto.setHidden("getBoundingClientRect", fn("getBoundingClientRect") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn createDomRectObj(0.0, 0.0, 0.0, 0.0)
                val r = engine.computeDomRect(el)
                createDomRectObj(r.x, r.y, r.width, r.height)
            })
            elemProto.setHidden("getClientRects", fn("getClientRects") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn GenericArray(jsGlobal)
                val r = engine.computeDomRect(el)
                if (r.width <= 0.0 && r.height <= 0.0) {
                    GenericArray(jsGlobal)
                } else {
                    GenericArray(jsGlobal, jsGlobal.Array, arrayOf(createDomRectObj(r.x, r.y, r.width, r.height)))
                }
            })

            definePrototypeAccessor(elemProto, "clientLeft", fn("get_clientLeft") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap(0.0)
                if (!el.isConnected) return@fn jsGlobal.wrap(0.0)
                val style = engine.getComputedStyleMap(el, requireLayout = false)
                val bw = WebCssMathEvaluatorLength(style["border-left-width"])
                jsGlobal.wrap(bw.roundToInt().toDouble())
            }, jsGlobal.NOOP)
            definePrototypeAccessor(elemProto, "clientTop", fn("get_clientTop") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap(0.0)
                if (!el.isConnected) return@fn jsGlobal.wrap(0.0)
                val style = engine.getComputedStyleMap(el, requireLayout = false)
                val bw = WebCssMathEvaluatorLength(style["border-top-width"])
                jsGlobal.wrap(bw.roundToInt().toDouble())
            }, jsGlobal.NOOP)
            definePrototypeAccessor(elemProto, "clientWidth", fn("get_clientWidth") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap(0.0)
                if (el === engine.document.documentElement) {
                    engine.ensureLayoutSynced()
                    val root = engine.session.rootNode
                    val cw = root.viewportContentWidth.takeIf { it > 0 } ?: engine.session.viewportWidth
                    return@fn jsGlobal.wrap(cw.toDouble())
                }
                if (!el.isConnected) return@fn jsGlobal.wrap(0.0)
                engine.ensureLayoutSynced()
                val style = engine.getComputedStyleMap(el, requireLayout = false)
                val bl = WebCssMathEvaluatorLength(style["border-left-width"])
                val br = WebCssMathEvaluatorLength(style["border-right-width"])
                jsGlobal.wrap((el.cachedLayoutWidth - bl - br).coerceAtLeast(0.0).roundToInt().toDouble())
            }, jsGlobal.NOOP)
            definePrototypeAccessor(elemProto, "clientHeight", fn("get_clientHeight") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap(0.0)
                if (el === engine.document.documentElement) {
                    engine.ensureLayoutSynced()
                    val root = engine.session.rootNode
                    val ch = root.viewportContentHeight.takeIf { it > 0 } ?: engine.session.viewportHeight
                    return@fn jsGlobal.wrap(ch.toDouble())
                }
                if (!el.isConnected) return@fn jsGlobal.wrap(0.0)
                engine.ensureLayoutSynced()
                val style = engine.getComputedStyleMap(el, requireLayout = false)
                val bt = WebCssMathEvaluatorLength(style["border-top-width"])
                val bb = WebCssMathEvaluatorLength(style["border-bottom-width"])
                jsGlobal.wrap((el.cachedLayoutHeight - bt - bb).coerceAtLeast(0.0).roundToInt().toDouble())
            }, jsGlobal.NOOP)

            definePrototypeAccessor(elemProto, "scrollWidth", fn("get_scrollWidth") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap(0.0)
                if (!el.isConnected) return@fn jsGlobal.wrap(0.0)
                engine.ensureLayoutSynced()
                val node = el.alienNode
                val isDocEl = el === engine.document.documentElement
                val root = engine.session.rootNode
                val minViewportW = if (isDocEl) {
                    (root.viewportContentWidth.takeIf { it > 0 } ?: engine.session.viewportWidth).toDouble()
                } else {
                    0.0
                }
                val rootScrollW = if (isDocEl) root.scrollWidth.toDouble() else 0.0
                val sw = maxOf(el.cachedLayoutWidth, (node?.scrollWidth ?: 0).toDouble(), rootScrollW, minViewportW)
                jsGlobal.wrap(sw.roundToInt().toDouble())
            }, jsGlobal.NOOP)
            definePrototypeAccessor(elemProto, "scrollHeight", fn("get_scrollHeight") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap(0.0)
                if (!el.isConnected) return@fn jsGlobal.wrap(0.0)
                engine.ensureLayoutSynced()
                val node = el.alienNode
                val isDocEl = el === engine.document.documentElement
                val root = engine.session.rootNode
                val minViewportH = if (isDocEl) {
                    (root.viewportContentHeight.takeIf { it > 0 } ?: engine.session.viewportHeight).toDouble()
                } else {
                    0.0
                }
                val rootScrollH = if (isDocEl) root.scrollHeight.toDouble() else 0.0
                val sh = maxOf(el.cachedLayoutHeight, (node?.scrollHeight ?: 0).toDouble(), rootScrollH, minViewportH)
                jsGlobal.wrap(sh.roundToInt().toDouble())
            }, jsGlobal.NOOP)
            fun resolveScrollTargetNode(el: WebDomElement): AlienWidgetNode? =
                if (el === engine.document.documentElement) engine.session.rootNode else el.alienNode

            fun applyElementScroll(el: WebDomElement, targetX: Double, targetY: Double): Boolean {
                engine.ensureLayoutSynced()
                val targetNode = resolveScrollTargetNode(el)
                val clampedX = targetX.coerceAtLeast(0.0)
                val clampedY = targetY.coerceAtLeast(0.0)
                val prevX = targetNode?.scrollOffsetX?.toDouble() ?: el.scrollLeftPx
                val prevY = targetNode?.scrollOffsetY?.toDouble() ?: el.scrollTopPx
                targetNode?.scrollTo(clampedX.roundToInt(), clampedY.roundToInt())
                val nextX = targetNode?.scrollOffsetX?.toDouble() ?: clampedX
                val nextY = targetNode?.scrollOffsetY?.toDouble() ?: clampedY
                el.scrollLeftPx = nextX
                el.scrollTopPx = nextY
                return nextX != prevX || nextY != prevY
            }

            definePrototypeAccessor(elemProto, "scrollLeft",
                fn("get_scrollLeft") { _this, _ ->
                    val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap(0.0)
                    engine.ensureLayoutSynced()
                    val value = resolveScrollTargetNode(el)?.scrollOffsetX?.toDouble() ?: el.scrollLeftPx
                    el.scrollLeftPx = value
                    jsGlobal.wrap(value)
                },
                fn("set_scrollLeft") { _this, p ->
                    val el = registry.unwrapElement(_this) ?: return@fn Undefined
                    val v = (p.getOrNull(0)?.toDouble() ?: 0.0).coerceAtLeast(0.0)
                    val curY = resolveScrollTargetNode(el)?.scrollOffsetY?.toDouble() ?: el.scrollTopPx
                    if (applyElementScroll(el, v, curY)) {
                        events.dispatchSimpleEvent(el, "scroll", bubbles = false)
                        if (el === engine.document.documentElement) {
                            events.dispatchSimpleEvent(windowObj, "scroll", bubbles = false)
                        }
                    }
                    Undefined
                }
            )
            definePrototypeAccessor(elemProto, "scrollTop",
                fn("get_scrollTop") { _this, _ ->
                    val el = registry.unwrapElement(_this) ?: return@fn jsGlobal.wrap(0.0)
                    engine.ensureLayoutSynced()
                    val value = resolveScrollTargetNode(el)?.scrollOffsetY?.toDouble() ?: el.scrollTopPx
                    el.scrollTopPx = value
                    jsGlobal.wrap(value)
                },
                fn("set_scrollTop") { _this, p ->
                    val el = registry.unwrapElement(_this) ?: return@fn Undefined
                    val v = (p.getOrNull(0)?.toDouble() ?: 0.0).coerceAtLeast(0.0)
                    val curX = resolveScrollTargetNode(el)?.scrollOffsetX?.toDouble() ?: el.scrollLeftPx
                    if (applyElementScroll(el, curX, v)) {
                        events.dispatchSimpleEvent(el, "scroll", bubbles = false)
                        if (el === engine.document.documentElement) {
                            events.dispatchSimpleEvent(windowObj, "scroll", bubbles = false)
                        }
                    }
                    Undefined
                }
            )

            val scrollToFn = fn("scrollTo") { _this, p ->
                val el = registry.unwrapElement(_this) ?: return@fn Undefined
                engine.ensureLayoutSynced()
                val curX = resolveScrollTargetNode(el)?.scrollOffsetX?.toDouble() ?: el.scrollLeftPx
                val curY = resolveScrollTargetNode(el)?.scrollOffsetY?.toDouble() ?: el.scrollTopPx
                val arg0 = p.getOrNull(0)
                val isOptsDict = arg0 is GenericObject &&
                    arg0 !is JSNumber.Instance &&
                    arg0 !is JSBoolean.Instance &&
                    arg0 !is JSString.Instance
                val x: Double
                val y: Double
                if (isOptsDict) {
                    x = arg0.get("left", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: curX
                    y = arg0.get("top", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: curY
                } else {
                    x = arg0?.toDouble() ?: 0.0
                    y = p.getOrNull(1)?.toDouble() ?: 0.0
                }
                applyElementScroll(el, x, y)
                events.dispatchSimpleEvent(el, "scroll", bubbles = false)
                if (el === engine.document.documentElement) {
                    events.dispatchSimpleEvent(windowObj, "scroll", bubbles = false)
                }
                Undefined
            }
            elemProto.setHidden("scrollTo", scrollToFn)
            elemProto.setHidden("scroll", scrollToFn)
            elemProto.setHidden("scrollBy", fn("scrollBy") { _this, p ->
                val el = registry.unwrapElement(_this) ?: return@fn Undefined
                engine.ensureLayoutSynced()
                val curX = resolveScrollTargetNode(el)?.scrollOffsetX?.toDouble() ?: el.scrollLeftPx
                val curY = resolveScrollTargetNode(el)?.scrollOffsetY?.toDouble() ?: el.scrollTopPx
                val arg0 = p.getOrNull(0)
                val isOptsDict = arg0 is GenericObject &&
                    arg0 !is JSNumber.Instance &&
                    arg0 !is JSBoolean.Instance &&
                    arg0 !is JSString.Instance
                val dx: Double
                val dy: Double
                if (isOptsDict) {
                    dx = arg0.get("left", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                    dy = arg0.get("top", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                } else {
                    dx = arg0?.toDouble() ?: 0.0
                    dy = p.getOrNull(1)?.toDouble() ?: 0.0
                }
                applyElementScroll(el, curX + dx, curY + dy)
                events.dispatchSimpleEvent(el, "scroll", bubbles = false)
                if (el === engine.document.documentElement) {
                    events.dispatchSimpleEvent(windowObj, "scroll", bubbles = false)
                }
                Undefined
            })
            elemProto.setHidden("scrollIntoView", fn("scrollIntoView") { _this, _ ->
                val el = registry.unwrapElement(_this) ?: return@fn Undefined
                if (!el.isConnected) return@fn Undefined
                engine.ensureLayoutSynced()
                var scroller: WebDomElement? = el.parentElement
                while (scroller != null) {
                    val ancStyle = engine.getComputedStyleMap(scroller, requireLayout = false)
                    val ov = ancStyle["overflow"]?.lowercase().orEmpty()
                    val ovy = ancStyle["overflow-y"]?.lowercase().orEmpty()
                    val aNode = scroller.alienNode
                    val canScroll = ov in setOf("auto", "scroll") ||
                        ovy in setOf("auto", "scroll") ||
                        (aNode != null && aNode.scrollHeight > aNode.bounds.height && scroller.lowerTagName != "body" && scroller.lowerTagName != "html")
                    if (canScroll) break
                    scroller = scroller.parentElement
                }
                val targetScroller = scroller ?: el.ownerDocument?.scrollingElement ?: el.ownerDocument?.body
                if (targetScroller != null) {
                    val sNode = if (targetScroller === engine.document.documentElement ||
                        (targetScroller === engine.document.body &&
                            (targetScroller.alienNode?.resolveVisualStyle()?.overflowY == com.nexustools.genericui.enums.bootstrap.OverflowBehavior.VISIBLE))
                    ) {
                        engine.session.rootNode
                    } else {
                        targetScroller.alienNode
                    }
                    val scrollerTop = sNode?.bounds?.y?.toDouble() ?: targetScroller.cachedLayoutY
                    val scrollerH = (sNode?.viewportContentHeight?.takeIf { it > 0 } ?: sNode?.bounds?.height)?.toDouble()
                        ?: targetScroller.cachedLayoutHeight
                    val maxScrollY = ((sNode?.scrollHeight?.toDouble() ?: scrollerH) - scrollerH).coerceAtLeast(0.0)
                    val curScrollY = sNode?.scrollOffsetY?.toDouble() ?: targetScroller.scrollTopPx
                    val targetY = (el.cachedLayoutY - scrollerTop + curScrollY).coerceIn(0.0, maxScrollY)
                    if (curScrollY != targetY) {
                        val curScrollX = sNode?.scrollOffsetX?.toDouble() ?: targetScroller.scrollLeftPx
                        applyElementScroll(targetScroller, curScrollX, targetY)
                        events.dispatchSimpleEvent(targetScroller, "scroll", bubbles = false)
                        if (sNode === engine.session.rootNode) {
                            events.dispatchSimpleEvent(windowObj, "scroll", bubbles = false)
                        }
                    }
                }
                Undefined
            })
        }
    }

    private fun installGeometryAndWebAnimationCtors() {
        fun makeDomRect(ctor: AbstractFunction?, x: Double, y: Double, w: Double, h: Double): GenericObject =
            (if (ctor != null) GenericObject(ctor, jsGlobal) else GenericObject(jsGlobal)).apply {
                set("x", jsGlobal.wrap(x))
                set("y", jsGlobal.wrap(y))
                set("width", jsGlobal.wrap(w))
                set("height", jsGlobal.wrap(h))
                set("top", jsGlobal.wrap(y))
                set("left", jsGlobal.wrap(x))
                set("right", jsGlobal.wrap(x + w))
                set("bottom", jsGlobal.wrap(y + h))
                setHidden("toJSON", fn("toJSON") { _this, _ -> _this })
            }

        val domRectReadOnlyCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val x = params.getOrNull(0)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                val y = params.getOrNull(1)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                val w = params.getOrNull(2)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                val h = params.getOrNull(3)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                return makeDomRect(this, x, y, w, h)
            }
            override fun name(): String = "DOMRectReadOnly"
        }
        domRectReadOnlyCtor.setHidden("fromRect", fn("fromRect") { _, p ->
            val r = p.getOrNull(0)
            val x = r?.get("x", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
            val y = r?.get("y", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
            val w = r?.get("width", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
            val h = r?.get("height", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
            makeDomRect(domRectReadOnlyCtor, x, y, w, h)
        })

        val domRectCtor = object : AbstractFunction(jsGlobal) {
            init {
                (prototype() as? GenericObject)?.setPrototypeOf(domRectReadOnlyCtor.prototype())
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val x = params.getOrNull(0)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                val y = params.getOrNull(1)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                val w = params.getOrNull(2)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                val h = params.getOrNull(3)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                return makeDomRect(this, x, y, w, h)
            }
            override fun name(): String = "DOMRect"
        }
        domRectCtor.setHidden("fromRect", domRectReadOnlyCtor.get("fromRect"))

        lateinit var domMatrixCtor: AbstractFunction
        fun createMatrixObj(
            ctor: AbstractFunction,
            a: Double = 1.0,
            b: Double = 0.0,
            c: Double = 0.0,
            d: Double = 1.0,
            e: Double = 0.0,
            f: Double = 0.0
        ): GenericObject {
            val isIdent = a == 1.0 && b == 0.0 && c == 0.0 && d == 1.0 && e == 0.0 && f == 0.0
            return GenericObject(ctor, jsGlobal).apply {
                set("a", jsGlobal.wrap(a))
                set("b", jsGlobal.wrap(b))
                set("c", jsGlobal.wrap(c))
                set("d", jsGlobal.wrap(d))
                set("e", jsGlobal.wrap(e))
                set("f", jsGlobal.wrap(f))
                set("m11", jsGlobal.wrap(a))
                set("m12", jsGlobal.wrap(b))
                set("m13", jsGlobal.wrap(0.0))
                set("m14", jsGlobal.wrap(0.0))
                set("m21", jsGlobal.wrap(c))
                set("m22", jsGlobal.wrap(d))
                set("m23", jsGlobal.wrap(0.0))
                set("m24", jsGlobal.wrap(0.0))
                set("m31", jsGlobal.wrap(0.0))
                set("m32", jsGlobal.wrap(0.0))
                set("m33", jsGlobal.wrap(1.0))
                set("m34", jsGlobal.wrap(0.0))
                set("m41", jsGlobal.wrap(e))
                set("m42", jsGlobal.wrap(f))
                set("m43", jsGlobal.wrap(0.0))
                set("m44", jsGlobal.wrap(1.0))
                set("is2D", jsGlobal.wrap(true))
                set("isIdentity", jsGlobal.wrap(isIdent))
                fun mult(oA: Double, oB: Double, oC: Double, oD: Double, oE: Double, oF: Double) =
                    createMatrixObj(
                        ctor,
                        a * oA + c * oB,
                        b * oA + d * oB,
                        a * oC + c * oD,
                        b * oC + d * oD,
                        a * oE + c * oF + e,
                        b * oE + d * oF + f
                    )
                setHidden("translate", fn("translate") { _, p ->
                    val tx = p.getOrNull(0)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                    val ty = p.getOrNull(1)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                    mult(1.0, 0.0, 0.0, 1.0, tx, ty)
                })
                setHidden("scale", fn("scale") { _, p ->
                    val sx = p.getOrNull(0)?.takeIf { it !== Undefined }?.toDouble() ?: 1.0
                    val sy = p.getOrNull(1)?.takeIf { it !== Undefined }?.toDouble() ?: sx
                    mult(sx, 0.0, 0.0, sy, 0.0, 0.0)
                })
                setHidden("rotate", fn("rotate") { _, p ->
                    val deg = p.getOrNull(0)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                    val rad = deg * PI / 180.0
                    val cs = cos(rad)
                    val sn = sin(rad)
                    mult(cs, sn, -sn, cs, 0.0, 0.0)
                })
                setHidden("multiply", fn("multiply") { _, p ->
                    val o = p.getOrNull(0)
                    val oA = o?.get("a", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 1.0
                    val oB = o?.get("b", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                    val oC = o?.get("c", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                    val oD = o?.get("d", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 1.0
                    val oE = o?.get("e", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                    val oF = o?.get("f", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                    mult(oA, oB, oC, oD, oE, oF)
                })
                setHidden("inverse", fn("inverse") { _, _ ->
                    val det = a * d - b * c
                    if (det == 0.0) {
                        createMatrixObj(ctor, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN)
                    } else {
                        createMatrixObj(
                            ctor,
                            d / det,
                            -b / det,
                            -c / det,
                            a / det,
                            (c * f - d * e) / det,
                            (b * e - a * f) / det
                        )
                    }
                })
                setHidden("transformPoint", fn("transformPoint") { _, p ->
                    val pt = p.getOrNull(0)
                    val px = pt?.get("x", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                    val py = pt?.get("y", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                    GenericObject(jsGlobal).apply {
                        set("x", jsGlobal.wrap(a * px + c * py + e))
                        set("y", jsGlobal.wrap(b * px + d * py + f))
                        set("z", jsGlobal.wrap(pt?.get("z", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0))
                        set("w", jsGlobal.wrap(pt?.get("w", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 1.0))
                    }
                })
                setHidden("toString", fn("toString") { _, _ -> jsGlobal.wrap("matrix($a, $b, $c, $d, $e, $f)") })
            }
        }

        fun makeMatrixCtor(name: String): AbstractFunction = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val initArg = params.getOrNull(0)
                if (initArg is GenericArray || initArg is AbstractArray<*>) {
                    val len = initArg.get("length").toInt()
                    if (len >= 6) {
                        return createMatrixObj(
                            this,
                            initArg.get(0).toDouble(), initArg.get(1).toDouble(),
                            initArg.get(2).toDouble(), initArg.get(3).toDouble(),
                            initArg.get(4).toDouble(), initArg.get(5).toDouble()
                        )
                    }
                }
                return createMatrixObj(this)
            }
            override fun name(): String = name
        }

        val domMatrixReadOnlyCtor = makeMatrixCtor("DOMMatrixReadOnly")
        domMatrixCtor = makeMatrixCtor("DOMMatrix").apply {
            (prototype() as? GenericObject)?.setPrototypeOf(domMatrixReadOnlyCtor.prototype())
        }
        val webKitCssMatrixCtor = makeMatrixCtor("WebKitCSSMatrix")

        val keyframeEffectCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val target = params.getOrNull(0) ?: Null
                val keyframes = params.getOrNull(1) ?: Null
                val options = params.getOrNull(2) ?: GenericObject(jsGlobal)
                return GenericObject(this, jsGlobal).apply {
                    set("target", target)
                    setHidden("getKeyframes", fn("getKeyframes") { _, _ ->
                        keyframes as? GenericArray ?: GenericArray(jsGlobal)
                    })
                    setHidden("setKeyframes", fn("setKeyframes") { _, _ -> Undefined })
                    setHidden("getTiming", fn("getTiming") { _, _ ->
                        if (options is GenericObject) options else GenericObject(jsGlobal).apply {
                            set("duration", options)
                        }
                    })
                }
            }
            override fun name(): String = "KeyframeEffect"
        }

        val animationCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val effect = params.getOrNull(0) ?: Null
                val timeline = params.getOrNull(1) ?: Null
                val anim = GenericObject(this, jsGlobal)
                anim.apply {
                    events.attachEventTargetMethods(this, this)
                    set("effect", effect)
                    set("timeline", timeline)
                    set("playState", jsGlobal.wrap("running"))
                    set("currentTime", jsGlobal.wrap(0.0))
                    set("playbackRate", jsGlobal.wrap(1.0))
                    set("onfinish", Null)
                    set("oncancel", Null)
                    set("ready", JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(anim) })
                    set("finished", JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(anim) })
                    setHidden("play", fn("play") { _, _ -> anim.set("playState", jsGlobal.wrap("running")); Undefined })
                    setHidden("pause", fn("pause") { _, _ -> anim.set("playState", jsGlobal.wrap("paused")); Undefined })
                    setHidden("cancel", fn("cancel") { _, _ ->
                        anim.set("playState", jsGlobal.wrap("idle"))
                        events.dispatchSimpleEvent(anim, "cancel", bubbles = false, cancelable = false)
                        Undefined
                    })
                    setHidden("finish", fn("finish") { _, _ ->
                        anim.set("playState", jsGlobal.wrap("finished"))
                        events.dispatchSimpleEvent(anim, "finish", bubbles = false, cancelable = false)
                        Undefined
                    })
                    setHidden("reverse", fn("reverse") { _, _ ->
                        val cur = anim.get("playbackRate").toDouble()
                        anim.set("playbackRate", jsGlobal.wrap(-cur))
                        Undefined
                    })
                    setHidden("updatePlaybackRate", fn("updatePlaybackRate") { _, p ->
                        anim.set("playbackRate", p.getOrNull(0) ?: jsGlobal.wrap(1.0))
                        Undefined
                    })
                }
                return anim
            }
            override fun name(): String = "Animation"
        }

        for ((name, ctor) in listOf(
            "DOMRectReadOnly" to domRectReadOnlyCtor,
            "DOMRect" to domRectCtor,
            "DOMMatrixReadOnly" to domMatrixReadOnlyCtor,
            "DOMMatrix" to domMatrixCtor,
            "WebKitCSSMatrix" to webKitCssMatrixCtor,
            "KeyframeEffect" to keyframeEffectCtor,
            "Animation" to animationCtor
        )) {
            windowObj.setHidden(name, ctor)
            jsGlobal.setHidden(name, ctor)
        }
    }

    private fun createDomRectObj(x: Double, y: Double, w: Double, h: Double): GenericObject =
        GenericObject(jsGlobal).apply {
            set("x", jsGlobal.wrap(x))
            set("y", jsGlobal.wrap(y))
            set("width", jsGlobal.wrap(w))
            set("height", jsGlobal.wrap(h))
            set("top", jsGlobal.wrap(y))
            set("left", jsGlobal.wrap(x))
            set("right", jsGlobal.wrap(x + w))
            set("bottom", jsGlobal.wrap(y + h))
            setHidden("toJSON", fn("toJSON") { _this, _ -> _this })
        }

    private fun evaluateMediaQuery(query: String, vw: Int, vh: Int): Boolean =
        WebCssMediaL4Evaluator.matches(
            rawHeader = query,
            viewportWidth = vw,
            viewportHeight = vh,
            prefersDark = engine.prefersDarkColorScheme
        )

    private fun WebCssMathEvaluatorLength(raw: String?): Double {
        if (raw.isNullOrBlank()) return 0.0
        val clean = raw.trim().lowercase()
        return clean.removeSuffix("px").toDoubleOrNull() ?: 0.0
    }

    private fun normalizeCssName(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("--")) return trimmed
        if ('-' in trimmed) return trimmed.lowercase()
        val sb = StringBuilder(trimmed.length + 4)
        for (ch in trimmed) {
            if (ch.isUpperCase()) sb.append('-').append(ch.lowercaseChar()) else sb.append(ch)
        }
        return sb.toString()
    }

    private fun extractDurationToken(raw: String): String? =
        DURATION_TOKEN_REGEX.find(raw)?.groupValues?.get(1)

    private fun parseDurationMs(raw: String): Float? {
        val t = raw.trim().lowercase()
        return when {
            t.endsWith("ms") -> t.dropLast(2).toFloatOrNull()
            t.endsWith("s") -> t.dropLast(1).toFloatOrNull()?.times(1000f)
            else -> t.toFloatOrNull()
        }
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
