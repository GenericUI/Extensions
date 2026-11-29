package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.TextOverflow
import com.nexustools.genericui.enums.css.CalcFunctionKind
import com.nexustools.genericui.enums.css.CalcOperator
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.ext.webview.WebPrecompiledUaStyleSheet
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledCompound
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledImportRef
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledKeyframe
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledKeyframeStop
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledRule
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledSelector
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledStyleSheet
import com.nexustools.genericui.ext.webview.desktop.css.WebCssMediaL4Evaluator
import com.nexustools.genericui.ext.webview.desktop.css.WebCssStylesheetCompiler
import com.nexustools.genericui.ext.webview.desktop.css.WebDeferredVarDecl
import com.nexustools.genericui.ext.webview.desktop.css.WebResolvedElementStyle
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssBinaryCache
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssEnumSchemaHash
import com.nexustools.genericui.ext.webview.desktop.dom.WebCssStyleSheetModel
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomNode
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomSelectorMatcher
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomShadowRoot
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CalcExpression
import com.nexustools.genericui.style.css.CompiledStyleRule
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssIterationCount
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssProperty
import com.nexustools.genericui.style.css.CssResolveContext
import com.nexustools.genericui.style.css.CssShadowList
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.genericui.style.css.CssTransitionProperty
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import com.nexustools.genericui.style.transition.CssTimingFunction
import kotlin.math.roundToInt

/**
 * Typed CSS cascade engine backed by [WebCssStylesheetCompiler] and [WebCssBinaryCache] (`GUIC` v1).
 *
 * Compiles UA, document, `@import`, `@media`, `@keyframes`, and Shadow DOM stylesheets into typed
 * [WebCompiledRule] / `ComponentStyle` representations with pre-tokenized `var(...)` declarations,
 * resolves W3C specificity + inheritance directly into [WebResolvedElementStyle] without intermediate
 * CSS string round-trips, and formats CSS strings lazily only when CSSOM `getComputedStyle` queries them.
 */
class WebCssCascadeResolver(
    private val resourceLoader: WebResourceLoader,
    val binaryCache: WebCssBinaryCache = WebCssBinaryCache(),
    private val onDiagnostic: ((String, String) -> Unit)? = null
) {
    private class ActiveRuleEntry(
        val compiledRule: WebCompiledRule,
        val selector: WebCompiledSelector,
        val isAuthor: Boolean,
        val activeIndex: Int
    )

    internal data class KeyframeStop(
        val offsetFraction: Float,
        val declarations: Map<String, String>
    )

    companion object {
        private val INHERITED_PROPERTIES = setOf(
            "color", "font-family", "font-size", "font-weight", "font-style",
            "line-height", "text-align", "text-indent", "text-transform", "letter-spacing",
            "word-spacing", "white-space", "visibility", "cursor", "direction",
            "list-style-type", "border-collapse", "border-spacing", "pointer-events"
        )

        private val INHERITED_CSS_PROPS = listOf(
            CssProperty.COLOR,
            CssProperty.FONT_FAMILY,
            CssProperty.FONT_SIZE,
            CssProperty.FONT_WEIGHT,
            CssProperty.FONT_STYLE,
            CssProperty.LINE_HEIGHT,
            CssProperty.LETTER_SPACING,
            CssProperty.TEXT_ALIGN,
            CssProperty.TEXT_INDENT,
            CssProperty.TEXT_TRANSFORM,
            CssProperty.WHITE_SPACE,
            CssProperty.VISIBILITY,
            CssProperty.CURSOR,
            CssProperty.POINTER_EVENTS,
            CssProperty.LIST_STYLE_TYPE,
            CssProperty.BORDER_COLLAPSE,
            CssProperty.BORDER_SPACING
        )

        private val NAMED_COLORS = mapOf(
            "transparent" to "rgba(0, 0, 0, 0)",
            "black" to "rgb(0, 0, 0)",
            "white" to "rgb(255, 255, 255)",
            "red" to "rgb(255, 0, 0)",
            "lime" to "rgb(0, 255, 0)",
            "green" to "rgb(0, 128, 0)",
            "blue" to "rgb(0, 0, 255)",
            "yellow" to "rgb(255, 255, 0)",
            "cyan" to "rgb(0, 255, 255)",
            "aqua" to "rgb(0, 255, 255)",
            "magenta" to "rgb(255, 0, 255)",
            "fuchsia" to "rgb(255, 0, 255)",
            "orange" to "rgb(255, 165, 0)",
            "purple" to "rgb(128, 0, 128)",
            "rebeccapurple" to "rgb(102, 51, 153)",
            "pink" to "rgb(255, 192, 203)",
            "gray" to "rgb(128, 128, 128)",
            "grey" to "rgb(128, 128, 128)",
            "silver" to "rgb(192, 192, 192)",
            "maroon" to "rgb(128, 0, 0)",
            "navy" to "rgb(0, 0, 128)",
            "teal" to "rgb(0, 128, 128)",
            "olive" to "rgb(128, 128, 0)",
            "gold" to "rgb(255, 215, 0)",
            "coral" to "rgb(255, 127, 80)",
            "crimson" to "rgb(220, 20, 60)",
            "indigo" to "rgb(75, 0, 130)"
        )

        private val UA_COMPILED_SHEET: WebCompiledStyleSheet by lazy {
            WebCssStylesheetCompiler.compileStyleSheet(
                cssText = WebPrecompiledUaStyleSheet.WEB_UA_SCSS_SOURCE,
                baseUrl = "about:ua",
                originOrder = 0
            )
        }
    }

    private val uaPrecompiled: PrecompiledStyleSheet = WebPrecompiledUaStyleSheet

    var scriptingEnabled: Boolean = true
    var sheetEpoch: Long = 1L
        private set

    private var activeRules: List<ActiveRuleEntry> = emptyList()
    private var idRuleBuckets: Map<String, IntArray> = emptyMap()
    private var classRuleBuckets: Map<String, IntArray> = emptyMap()
    private var tagRuleBuckets: Map<String, IntArray> = emptyMap()
    private var universalRuleBucket: IntArray = IntArray(0)
    private var pseudoElementRuleIndices: IntArray = IntArray(0)
    private val compiledKeyframes: LinkedHashMap<String, WebCompiledKeyframe> = LinkedHashMap()
    private val keyframesRegistry: LinkedHashMap<String, List<KeyframeStop>> = LinkedHashMap()
    private val registeredFontFaces: ArrayList<Map<String, String>> = ArrayList()
    private val registeredProperties: LinkedHashMap<String, Map<String, String>> = LinkedHashMap()

    fun getRegisteredFontFaces(): List<Map<String, String>> = registeredFontFaces.toList()
    fun getRegisteredCustomProperties(): Map<String, Map<String, String>> = registeredProperties.toMap()

    fun rebuildFromDocument(
        doc: WebDomDocument,
        viewportWidth: Int,
        viewportHeight: Int
    ): List<PrecompiledStyleSheet> {
        if (doc.styleSheets.isEmpty()) {
            fun collectInlineStyleElements(node: WebDomNode) {
                for (c in node.childNodes) {
                    if (c is WebDomElement) {
                        if (c.lowerTagName == "style") {
                            doc.styleSheets.add(
                                WebCssStyleSheetModel(ownerNode = c, initialCss = c.textContent)
                            )
                        } else {
                            collectInlineStyleElements(c)
                        }
                    }
                }
            }
            doc.documentElement?.let { collectInlineStyleElements(it) }
        }

        val compiledSheets = ArrayList<PrecompiledStyleSheet>()
        compiledSheets.add(uaPrecompiled)

        val collectedActive = ArrayList<ActiveRuleEntry>()
        compiledKeyframes.clear()
        keyframesRegistry.clear()
        registeredFontFaces.clear()
        registeredProperties.clear()

        // 1. UA rules (lazily compiled once per process, filtered for viewport @media)
        var originCounter = 0
        for (rule in UA_COMPILED_SHEET.rules) {
            if (rule.mediaQuery != null && !WebCssMediaL4Evaluator.matches(rule.mediaQuery.rawHeader, viewportWidth, viewportHeight)) continue
            for (sel in rule.selectors) {
                collectedActive.add(
                    ActiveRuleEntry(
                        compiledRule = rule,
                        selector = sel,
                        isAuthor = false,
                        activeIndex = collectedActive.size
                    )
                )
            }
        }
        originCounter++

        val importResolver: (String, String) -> Pair<WebCompiledImportRef, String>? = { rawImportUrl, baseUrl ->
            if (resourceLoader.isAbortedProvider?.invoke() == true) {
                null
            } else {
                val res = resourceLoader.loadSubresourceSync(rawImportUrl, baseUrl)
                if (res.ok) {
                    val text = res.decodeUtf8Text()
                    val ref = WebCompiledImportRef(
                        resolvedUrl = res.url,
                        contentSha256Hex = WebCssEnumSchemaHash.sha256Hex(res.bytes),
                        etag = res.headers["etag"],
                        lastModified = res.headers["last-modified"]
                    )
                    ref to text
                } else {
                    null
                }
            }
        }

        val importHashValidator: (WebCompiledImportRef) -> Boolean = { ref ->
            if (resourceLoader.isAbortedProvider?.invoke() == true) {
                true
            } else {
                val res = resourceLoader.loadSubresourceSync(ref.resolvedUrl, doc.url)
                res.ok && WebCssEnumSchemaHash.sha256Hex(res.bytes) == ref.contentSha256Hex
            }
        }

        // 2. Document <style>, <link rel="stylesheet">, and document.adoptedStyleSheets
        val allDocSheets = doc.styleSheets + doc.adoptedStyleSheets
        for ((idx, sheetModel) in allDocSheets.withIndex()) {
            if (resourceLoader.isAbortedProvider?.invoke() == true) break
            if (sheetModel.disabled) continue
            val rawCss = sheetModel.serializeCssText()
            if (rawCss.isBlank()) continue
            val baseUrl = sheetModel.href ?: doc.url
            val sheetOrigin = originCounter++

            val compiled = try {
                val cached = sheetModel.cachedCompiledSheet
                if (cached != null &&
                    sheetModel.cachedCompiledRevision == sheetModel.revision &&
                    cached.imports.all(importHashValidator)
                ) {
                    cached
                } else {
                    binaryCache.getOrCompile(
                        sourceUrl = baseUrl,
                        cssText = rawCss,
                        etag = sheetModel.etag,
                        lastModified = sheetModel.lastModified,
                        originOrder = sheetOrigin,
                        scopeId = null,
                        importResolver = importResolver,
                        importHashValidator = importHashValidator
                    ).also {
                        sheetModel.cachedCompiledSheet = it
                        sheetModel.cachedCompiledRevision = sheetModel.revision
                    }
                }
            } catch (t: Throwable) {
                onDiagnostic?.invoke("warn", "Failed compiling CSS sheet $idx: ${t.message}")
                null
            }
            if (compiled != null) {
                appendCompiledSheet(
                    compiled = compiled,
                    sheetName = "doc-sheet-$idx",
                    resourcePath = "styles/doc-sheet-$idx.css",
                    rawCss = rawCss,
                    scopeId = null,
                    viewportWidth = viewportWidth,
                    viewportHeight = viewportHeight,
                    collectedActive = collectedActive,
                    compiledSheetsOut = compiledSheets
                )
            }
        }

        // 3. ShadowRoot scoped styles
        fun collectShadowSheets(node: WebDomNode) {
            if (node is WebDomElement && node.shadowRoot != null) {
                val sr = node.shadowRoot!!
                val srStyles = collectShadowStyleText(sr)
                if (srStyles.isNotBlank()) {
                    val srOrigin = originCounter++
                    val srUrl = if (doc.url.isNotEmpty()) "${doc.url}#shadow-${sr.scopeId}" else "inline:shadow:${sr.scopeId}"
                    val compiledSr = try {
                        binaryCache.getOrCompile(
                            sourceUrl = srUrl,
                            cssText = srStyles,
                            originOrder = srOrigin,
                            scopeId = sr.scopeId,
                            importResolver = importResolver,
                            importHashValidator = importHashValidator
                        )
                    } catch (t: Throwable) {
                        onDiagnostic?.invoke("warn", "Ignoring malformed shadow stylesheet '${sr.scopeId}': ${t.message}")
                        null
                    }
                    if (compiledSr != null) {
                        appendCompiledSheet(
                            compiled = compiledSr,
                            sheetName = sr.scopeId,
                            resourcePath = "styles/${sr.scopeId}.css",
                            rawCss = srStyles,
                            scopeId = sr.scopeId,
                            viewportWidth = viewportWidth,
                            viewportHeight = viewportHeight,
                            collectedActive = collectedActive,
                            compiledSheetsOut = compiledSheets
                        )
                    }
                }
                for (c in sr.childNodes) collectShadowSheets(c)
            }
            for (c in node.childNodes) collectShadowSheets(c)
        }
        doc.documentElement?.let { collectShadowSheets(it) }

        activeRules = collectedActive
        rebuildRuleBuckets(collectedActive)
        sheetEpoch++
        return compiledSheets
    }

    private fun appendCompiledSheet(
        compiled: WebCompiledStyleSheet,
        sheetName: String,
        resourcePath: String,
        rawCss: String,
        scopeId: String?,
        viewportWidth: Int,
        viewportHeight: Int,
        collectedActive: MutableList<ActiveRuleEntry>,
        compiledSheetsOut: MutableList<PrecompiledStyleSheet>
    ) {
        registeredFontFaces.addAll(compiled.fontFaces)
        for (rp in compiled.registeredProperties) {
            rp["name"]?.let { registeredProperties[it] = rp }
        }
        val alienRules = ArrayList<CompiledStyleRule>(compiled.rules.size)
        var sourceIdx = 0
        for (rule in compiled.rules) {
            if (rule.mediaQuery != null && !WebCssMediaL4Evaluator.matches(rule.mediaQuery.rawHeader, viewportWidth, viewportHeight)) {
                continue
            }
            for (sel in rule.selectors) {
                collectedActive.add(
                    ActiveRuleEntry(
                        compiledRule = rule,
                        selector = sel,
                        isAuthor = true,
                        activeIndex = collectedActive.size
                    )
                )
                val alienSelector = if (scopeId != null) {
                    rewriteSelectorForAlienScope(sel.rawSelectorText, scopeId)
                } else {
                    sel.rawSelectorText
                }
                alienRules.add(
                    CompiledStyleRule(
                        selector = alienSelector,
                        style = ComponentStyle().apply { copyFrom(rule.staticStyle) },
                        specificity = sel.specificityPacked,
                        sourceOrder = sourceIdx++
                    )
                )
            }
        }
        val kfMap = LinkedHashMap<String, Map<String, Map<String, String>>>()
        for (kf in compiled.keyframes) {
            compiledKeyframes[kf.name] = kf
            keyframesRegistry[kf.name] = kf.stops.map { stop ->
                KeyframeStop(stop.offsetFraction, formatKeyframeStopDeclarations(stop))
            }
            val stopDecls = LinkedHashMap<String, Map<String, String>>()
            for (stop in kf.stops) {
                val pctKey = "${(stop.offsetFraction * 100f).roundToInt()}%"
                stopDecls[pctKey] = formatKeyframeStopDeclarations(stop)
            }
            kfMap[kf.name] = stopDecls
        }

        val cssSheet = CssStyleSheet.precompiledFromCompiledRules(
            compiledRules = alienRules,
            keyframes = kfMap,
            rawCss = rawCss
        )
        compiledSheetsOut.add(
            object : PrecompiledStyleSheet {
                override val name: String = sheetName
                override val styleSheet: CssStyleSheet = cssSheet
                override val rawCss: String = rawCss
                override val cssResourcePath: String = resourcePath
                override val compiledRules: List<CompiledStyleRule> = alienRules
            }
        )
    }

    private fun rewriteSelectorForAlienScope(rawSelector: String, scopeId: String): String {
        val trim = rawSelector.trim()
        return if (trim.startsWith(":host", ignoreCase = true)) {
            val suffix = trim.substring(5).trim()
            if (suffix.startsWith("(")) {
                val end = suffix.indexOf(')')
                val inner = if (end > 1) suffix.substring(1, end).trim() else ""
                val rest = if (end >= 0 && end + 1 < suffix.length) suffix.substring(end + 1) else ""
                """[data-gui-shadow-host="$scopeId"]$inner$rest"""
            } else {
                """[data-gui-shadow-host="$scopeId"]$suffix"""
            }
        } else {
            """[data-gui-shadow-scope="$scopeId"] $trim, [data-gui-shadow-scope="$scopeId"]$trim"""
        }
    }

    private fun rebuildRuleBuckets(rules: List<ActiveRuleEntry>) {
        val ids = LinkedHashMap<String, MutableList<Int>>()
        val classes = LinkedHashMap<String, MutableList<Int>>()
        val tags = LinkedHashMap<String, MutableList<Int>>()
        val universalList = ArrayList<Int>()
        val pseudoList = ArrayList<Int>()

        for ((index, entry) in rules.withIndex()) {
            val sel = entry.selector
            if (sel.pseudoElement != null) {
                pseudoList.add(index)
            }
            when (sel.bucketKind) {
                WebCompiledSelector.BUCKET_ID -> {
                    val key = sel.bucketKey
                    if (!key.isNullOrEmpty()) ids.getOrPut(key) { ArrayList() }.add(index)
                    else universalList.add(index)
                }
                WebCompiledSelector.BUCKET_CLASS -> {
                    val key = sel.bucketKey
                    if (!key.isNullOrEmpty()) classes.getOrPut(key) { ArrayList() }.add(index)
                    else universalList.add(index)
                }
                WebCompiledSelector.BUCKET_TAG -> {
                    val key = sel.bucketKey
                    if (!key.isNullOrEmpty()) tags.getOrPut(key) { ArrayList() }.add(index)
                    else universalList.add(index)
                }
                else -> universalList.add(index)
            }
        }

        idRuleBuckets = ids.mapValues { (_, list) -> list.toIntArray() }
        classRuleBuckets = classes.mapValues { (_, list) -> list.toIntArray() }
        tagRuleBuckets = tags.mapValues { (_, list) -> list.toIntArray() }
        universalRuleBucket = universalList.toIntArray()
        pseudoElementRuleIndices = pseudoList.toIntArray()
    }

    internal fun hasAnyKeyframes(): Boolean = keyframesRegistry.isNotEmpty()

    internal fun getKeyframeStops(name: String): List<KeyframeStop>? =
        keyframesRegistry[name] ?: keyframesRegistry.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    fun syncDocumentStyleSheets(
        doc: WebDomDocument,
        session: AlienRenderSession,
        viewportWidth: Int,
        viewportHeight: Int
    ) {
        val compiledSheets = rebuildFromDocument(doc, viewportWidth, viewportHeight)

        // Detach AlienPrecompiledBootstrapStyleSheet (bootstrap.scss) and host GenericUI style.scss/theme.scss
        // (`insertApplicationStyleSheets = -1`), mounting WebPrecompiledUaStyleSheet (web.scss) at index 0.
        session.styleSheets.clear()
        session.styleSheets.addAll(compiledSheets)
        session.insertApplicationStyleSheets = -1
        session.requestLayoutAndRepaint()
    }

    /**
     * Resolves [element] directly into typed [WebResolvedElementStyle] (`ComponentStyle` / `ComputedStyle`)
     * using pre-compiled buckets and pre-tokenized `var(...)` descriptors with zero `parseInlineStyle` calls.
     */
    fun resolveElementStyle(
        element: WebDomElement,
        viewportWidth: Int,
        viewportHeight: Int,
        pseudoElement: String? = null
    ): WebResolvedElementStyle {
        val parentResolved = (element.parentNode as? WebDomElement)?.let { parentEl ->
            if (parentEl.cachedResolvedElementStyle != null &&
                parentEl.cachedResolvedSheetEpoch == sheetEpoch &&
                parentEl.cachedResolvedElementInlineRev == parentEl.inlineStyleRevision &&
                parentEl.animatedStyleOverrides.isEmpty() &&
                parentEl.cachedResolvedViewportW == viewportWidth &&
                parentEl.cachedResolvedViewportH == viewportHeight
            ) {
                parentEl.cachedResolvedElementStyle!!
            } else {
                resolveElementStyle(parentEl, viewportWidth, viewportHeight, null)
            }
        }

        val normalizedPseudo = pseudoElement
            ?.trim()
            ?.removePrefix("::")
            ?.removePrefix(":")
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() }

        val rules = activeRules
        val matched = ArrayList<ActiveRuleEntry>(16)
        val seenRuleIndices = HashSet<Int>(32)

        fun evaluateEntry(entry: ActiveRuleEntry) {
            val sel = entry.selector
            if (normalizedPseudo == null) {
                if (sel.pseudoElement != null) return
            } else {
                if (sel.pseudoElement != normalizedPseudo) return
            }

            val scopeId = entry.compiledRule.scopeId
            val lastCompound = sel.compounds.lastOrNull()
            val isHostSel = lastCompound != null && (lastCompound.pseudoMask and WebCompiledCompound.PSEUDO_HOST) != 0L
            val isSlottedSel = lastCompound != null && (lastCompound.pseudoMask and WebCompiledCompound.PSEUDO_SLOTTED) != 0L
            val ownerShadowRoot = findOwningShadowRoot(element)
            val effectiveScopeRoot: WebDomNode?
            if (scopeId != null) {
                if (isHostSel) {
                    if (element.shadowRoot?.scopeId != scopeId) return
                    effectiveScopeRoot = element.shadowRoot
                } else if (isSlottedSel) {
                    val parentShadow = element.parentElement?.shadowRoot
                    if (parentShadow?.scopeId != scopeId) return
                    effectiveScopeRoot = parentShadow
                } else {
                    if (ownerShadowRoot?.scopeId != scopeId) return
                    effectiveScopeRoot = ownerShadowRoot
                }
            } else {
                effectiveScopeRoot = ownerShadowRoot ?: element.ownerDocument
            }

            if (entry.compiledRule.containerQuery != null &&
                !matchesContainerQuery(element, entry.compiledRule.containerQuery, viewportWidth, viewportHeight)
            ) {
                return
            }

            if (WebDomSelectorMatcher.matchesCompiled(element, sel, effectiveScopeRoot)) {
                matched.add(entry)
            }
        }

        fun checkBucket(bucket: IntArray?) {
            if (bucket == null || bucket.isEmpty()) return
            for (ruleIdx in bucket) {
                if (seenRuleIndices.add(ruleIdx)) {
                    evaluateEntry(rules[ruleIdx])
                }
            }
        }

        if (normalizedPseudo != null) {
            checkBucket(pseudoElementRuleIndices)
        } else {
            checkBucket(universalRuleBucket)
            checkBucket(tagRuleBuckets[element.lowerTagName])
            for (cls in element.classOrder) {
                checkBucket(classRuleBuckets[cls])
            }
            val elId = element.id
            if (elId.isNotEmpty()) {
                checkBucket(idRuleBuckets[elId])
            }
        }

        // Cascade order: UA (false) -> Author (true), then @layer order (layered < unlayered), then originOrder, specificity, activeIndex
        matched.sortWith { a, b ->
            if (a.isAuthor != b.isAuthor) {
                return@sortWith if (!a.isAuthor) -1 else 1
            }
            if (a.compiledRule.layerOrder != b.compiledRule.layerOrder) {
                return@sortWith a.compiledRule.layerOrder.compareTo(b.compiledRule.layerOrder)
            }
            if (a.compiledRule.originOrder != b.compiledRule.originOrder) {
                return@sortWith a.compiledRule.originOrder.compareTo(b.compiledRule.originOrder)
            }
            val specCmp = a.selector.compareTo(b.selector)
            if (specCmp != 0) specCmp else a.activeIndex.compareTo(b.activeIndex)
        }

        // 1. Custom properties: @property defaults + parent inheritance + matched rules + inline
        val resolvedVars = LinkedHashMap<String, String>()
        if (parentResolved != null) {
            for ((pk, pv) in parentResolved.resolvedCustomProperties) {
                val propMeta = registeredProperties[pk]
                val inheritsProp = propMeta?.get("inherits")?.trim()?.lowercase() != "false"
                if (inheritsProp) resolvedVars[pk] = pv
            }
        }
        for ((regName, regMeta) in registeredProperties) {
            if (!resolvedVars.containsKey(regName)) {
                regMeta["initial-value"]?.takeIf { it.isNotEmpty() }?.let { resolvedVars[regName] = it }
            }
        }
        for (entry in matched) {
            if (entry.compiledRule.customProperties.isNotEmpty()) {
                resolvedVars.putAll(entry.compiledRule.customProperties)
            }
        }

        val (inlineStatic, inlineDeferred, inlineCustom, inlineExtra, inlineExtraImp) = if (pseudoElement == null) {
            obtainCompiledInlineDeclarations(element)
        } else {
            InlineCompiledParts.EMPTY
        }
        if (inlineCustom.isNotEmpty()) {
            resolvedVars.putAll(inlineCustom)
        }
        // Resolve nested var(--*) inside custom property values
        if (resolvedVars.isNotEmpty()) {
            val keys = resolvedVars.keys.toList()
            for (k in keys) {
                val raw = resolvedVars[k] ?: continue
                if (raw.contains("var(", ignoreCase = true)) {
                    resolvedVars[k] = WebCssStylesheetCompiler.resolveVarTokens(
                        WebCssStylesheetCompiler.tokenizeVarExpression(raw),
                        resolvedVars
                    )
                }
            }
        }

        // 2. Typed ComponentStyle merging with W3C inheritance & !important precedence
        val authorStyle = ComponentStyle()
        val inlineStyle = ComponentStyle()
        val mergedStyle = ComponentStyle()
        val extraProps = LinkedHashMap<String, String>()
        val extraImportant = LinkedHashSet<String>()

        // Inherit W3C inherited properties from parent if available
        val parentMerged = parentResolved?.mergedStyle
        if (parentMerged != null) {
            for (inhProp in INHERITED_CSS_PROPS) {
                if (parentMerged.hasProperty(inhProp)) {
                    copySingleTypedProperty(parentMerged, mergedStyle, inhProp)
                }
            }
        }
        if (parentResolved != null) {
            for (inhName in INHERITED_PROPERTIES) {
                parentResolved.resolvedExtraProperties[inhName]?.let { extraProps[inhName] = it }
            }
        }

        // Merge UA & Author static ComponentStyles
        for (entry in matched) {
            val st = entry.compiledRule.staticStyle
            if (!st.isEmpty()) {
                mergedStyle.mergeFrom(st, respectImportant = true)
                if (entry.isAuthor) {
                    authorStyle.mergeFrom(st, respectImportant = true)
                }
            }
            for ((ek, ev) in entry.compiledRule.extraDecls) {
                val isImp = ek in entry.compiledRule.extraImportantProps
                if (isImp) {
                    extraImportant.add(ek)
                    extraProps[ek] = ev
                } else if (ek !in extraImportant) {
                    extraProps[ek] = ev
                }
            }
        }

        if (normalizedPseudo == null && scriptingEnabled && element.lowerTagName == "noscript") {
            mergedStyle.display = CssDisplay.NONE
            authorStyle.display = CssDisplay.NONE
        }

        // Inline style (compiled once per inlineStyleRevision)
        if (normalizedPseudo == null && !inlineStatic.isEmpty()) {
            inlineStyle.copyFrom(inlineStatic)
            mergedStyle.mergeFrom(inlineStatic, respectImportant = true)
        }
        if (normalizedPseudo == null) {
            for ((ek, ev) in inlineExtra) {
                val isImp = ek in inlineExtraImp
                if (isImp) {
                    extraImportant.add(ek)
                    extraProps[ek] = ev
                } else if (ek !in extraImportant) {
                    extraProps[ek] = ev
                }
            }
        }

        // Animated overrides
        val animDeferred = ArrayList<WebDeferredVarDecl>()
        if (normalizedPseudo == null && element.animatedStyleOverrides.isNotEmpty()) {
            for ((ak, av) in element.animatedStyleOverrides) {
                val prop = CssProperty.fromCssName(ak)
                if (prop != null && mergedStyle.isImportant(prop)) continue
                if (ak in extraImportant) continue
                if (av.contains("var(", ignoreCase = true) || av.contains("calc(", ignoreCase = true) ||
                    av.equals("inherit", ignoreCase = true) || av.equals("currentcolor", ignoreCase = true)
                ) {
                    animDeferred.add(
                        WebDeferredVarDecl(
                            propertyName = ak,
                            cssProperty = prop,
                            important = false,
                            rawValue = av,
                            tokens = WebCssStylesheetCompiler.tokenizeVarExpression(av),
                            hasMathFunc = av.contains("calc(", ignoreCase = true) ||
                                av.contains("min(", ignoreCase = true) ||
                                av.contains("max(", ignoreCase = true) ||
                                av.contains("clamp(", ignoreCase = true)
                        )
                    )
                } else {
                    WebCssStylesheetCompiler.parseStaticDeclaration(inlineStyle, extraProps, extraImportant, ak, av, important = false)
                    WebCssStylesheetCompiler.parseStaticDeclaration(mergedStyle, extraProps, extraImportant, ak, av, important = false)
                }
            }
        }

        val rootFontSize = element.ownerDocument?.documentElement?.resolvedFontSizePx ?: 16f
        val parentFontSize = parentResolved?.fontSizePx ?: 16f
        val parentEl = element.parentNode as? WebDomElement

        // Helper to apply deferred declarations
        fun applyDeferredDecl(decl: WebDeferredVarDecl, target: ComponentStyle, isInline: Boolean) {
            val prop = decl.cssProperty
            if (!decl.important) {
                if (prop != null && target.isImportant(prop)) return
                if (decl.propertyName in extraImportant) return
            }
            val resolvedStr = if (decl.tokens.isNotEmpty()) {
                WebCssStylesheetCompiler.resolveVarTokens(decl.tokens, resolvedVars)
            } else {
                decl.rawValue
            }
            if (resolvedStr.isEmpty()) return
            val lowerVal = resolvedStr.lowercase()
            when (lowerVal) {
                "inherit" -> {
                    if (prop != null && parentMerged != null && parentMerged.hasProperty(prop)) {
                        copySingleTypedProperty(parentMerged, target, prop, decl.important)
                    } else if (parentResolved != null) {
                        parentResolved.resolvedExtraProperties[decl.propertyName]?.let { pv ->
                            extraProps[decl.propertyName] = pv
                            if (decl.important) extraImportant.add(decl.propertyName)
                        }
                    }
                    return
                }
                "initial", "unset" -> {
                    if (lowerVal == "unset" && prop != null && prop in INHERITED_CSS_PROPS && parentMerged != null && parentMerged.hasProperty(prop)) {
                        copySingleTypedProperty(parentMerged, target, prop, decl.important)
                    } else if (prop != null) {
                        clearSingleTypedProperty(target, prop)
                    }
                    return
                }
            }
            val finalVal = if (lowerVal.contains("currentcolor") && decl.propertyName != "color") {
                val curColor = mergedStyle.color?.toCssRgbaString() ?: parentMerged?.color?.toCssRgbaString() ?: "rgb(0, 0, 0)"
                resolvedStr.replace(Regex("currentcolor", RegexOption.IGNORE_CASE), curColor)
            } else {
                resolvedStr
            }
            val evaluatedVal = if (decl.hasMathFunc || finalVal.contains("calc(", ignoreCase = true) ||
                finalVal.contains("min(", ignoreCase = true) || finalVal.contains("max(", ignoreCase = true) ||
                finalVal.contains("clamp(", ignoreCase = true)
            ) {
                resolveCssValue(
                    prop = decl.propertyName,
                    rawValue = finalVal,
                    scopeVars = resolvedVars,
                    fontSizePx = parentFontSize,
                    rootFontSizePx = rootFontSize,
                    viewportWidth = viewportWidth,
                    viewportHeight = viewportHeight,
                    parentElement = parentEl
                )
            } else {
                finalVal
            }
            WebCssStylesheetCompiler.parseStaticDeclaration(target, extraProps, extraImportant, decl.propertyName, evaluatedVal, decl.important)
            if (isInline && target !== inlineStyle) {
                WebCssStylesheetCompiler.parseStaticDeclaration(inlineStyle, extraProps, extraImportant, decl.propertyName, evaluatedVal, decl.important)
            }
        }

        // Apply rule deferred declarations (author & UA)
        for (entry in matched) {
            for (decl in entry.compiledRule.deferredDecls) {
                applyDeferredDecl(decl, mergedStyle, isInline = false)
                if (entry.isAuthor) {
                    applyDeferredDecl(decl, authorStyle, isInline = false)
                }
            }
        }
        // Apply inline & animated deferred declarations
        if (normalizedPseudo == null) {
            for (decl in inlineDeferred) {
                applyDeferredDecl(decl, mergedStyle, isInline = true)
            }
            for (decl in animDeferred) {
                applyDeferredDecl(decl, mergedStyle, isInline = true)
            }
        }

        // Merge individual corner radii from extraProps if specified (border-top-left-radius etc.)
        mergeIndividualCornerRadii(mergedStyle, extraProps)

        // CSS Cascade L5: for !important rules inside @layer, earlier layers beat later layers and unlayered !important
        if (matched.any {
                it.isAuthor && it.compiledRule.layerOrder != Int.MAX_VALUE &&
                    (it.compiledRule.extraImportantProps.isNotEmpty() ||
                        it.compiledRule.deferredDecls.any { d -> d.important } ||
                        CssProperty.entries.any { p -> it.compiledRule.staticStyle.isImportant(p) })
            }
        ) {
            val impSorted = matched.sortedWith { a, b ->
                if (a.isAuthor != b.isAuthor) return@sortedWith if (a.isAuthor) -1 else 1
                val la = a.compiledRule.layerOrder
                val lb = b.compiledRule.layerOrder
                if (la != lb) return@sortedWith lb.compareTo(la) // Int.MAX_VALUE (unlayered) first, layer 1 last
                if (a.compiledRule.originOrder != b.compiledRule.originOrder) {
                    return@sortedWith a.compiledRule.originOrder.compareTo(b.compiledRule.originOrder)
                }
                val specCmp = a.selector.compareTo(b.selector)
                if (specCmp != 0) specCmp else a.activeIndex.compareTo(b.activeIndex)
            }
            for (entry in impSorted) {
                val st = entry.compiledRule.staticStyle
                for (prop in CssProperty.entries) {
                    if (st.isImportant(prop)) {
                        copySingleTypedProperty(st, mergedStyle, prop, important = true)
                        if (entry.isAuthor) copySingleTypedProperty(st, authorStyle, prop, important = true)
                    }
                }
                for (ek in entry.compiledRule.extraImportantProps) {
                    entry.compiledRule.extraDecls[ek]?.let { ev -> extraProps[ek] = ev }
                }
                for (decl in entry.compiledRule.deferredDecls) {
                    if (decl.important) {
                        applyDeferredDecl(decl, mergedStyle, isInline = false)
                        if (entry.isAuthor) applyDeferredDecl(decl, authorStyle, isInline = false)
                    }
                }
            }
        }

        // Resolve any static `currentcolor` values in extraProps against resolved `color`
        val resolvedColorCss = mergedStyle.color?.toCssRgbaString()
            ?: parentMerged?.color?.toCssRgbaString()
            ?: "rgb(0, 0, 0)"
        if (extraProps.isNotEmpty()) {
            for (k in extraProps.keys.toList()) {
                val ev = extraProps[k] ?: continue
                if (ev.contains("currentcolor", ignoreCase = true) && k != "color") {
                    extraProps[k] = ev.replace(Regex("currentcolor", RegexOption.IGNORE_CASE), resolvedColorCss)
                }
            }
        }

        // Resolve attr(...) in ::before / ::after content
        if (normalizedPseudo == "before" || normalizedPseudo == "after") {
            val rawContent = extraProps["content"]
            if (rawContent != null && rawContent.contains("attr(", ignoreCase = true)) {
                val expanded = resolveContentAttr(rawContent, element)
                extraProps["content"] = expanded
                com.nexustools.genericui.style.css.CssContentValue.parse(expanded)?.let {
                    mergedStyle.content = it
                }
            }
        }

        // Resolve effective pixel font size
        val fontSizePx = mergedStyle.fontSize?.let { fsLen ->
            val ctx = CssResolveContext(
                parentFontSizePx = parentFontSize,
                rootFontSizePx = rootFontSize,
                referenceBasisPx = parentFontSize,
                viewportWidthPx = viewportWidth.toFloat(),
                viewportHeightPx = viewportHeight.toFloat()
            )
            fsLen.resolvePx(ctx)
        } ?: parentFontSize
        element.resolvedFontSizePx = fontSizePx

        // Also update resolvedFontSize in mergedStyle if fontSize was relative so Alien node paints exact px
        if (mergedStyle.fontSize != null && mergedStyle.fontSize!!.unit != CssUnit.PX) {
            val imp = mergedStyle.isImportant(CssProperty.FONT_SIZE)
            mergedStyle.fontSize = CssLength.px(fontSizePx)
            if (imp) mergedStyle.markImportant(CssProperty.FONT_SIZE, true)
        }

        val authorComputed: ComputedStyle = authorStyle.toComputedStyle()
        val computed: ComputedStyle = mergedStyle.toComputedStyle()

        val resolved = WebResolvedElementStyle(
            authorStyle = authorStyle,
            inlineStyle = inlineStyle,
            mergedStyle = mergedStyle,
            authorComputedStyle = authorComputed,
            computedStyle = computed,
            resolvedCustomProperties = resolvedVars,
            resolvedExtraProperties = extraProps,
            fontSizePx = fontSizePx
        )

        if (normalizedPseudo == null) {
            element.cachedResolvedElementStyle = resolved
            element.cachedResolvedSheetEpoch = sheetEpoch
            element.cachedResolvedViewportW = viewportWidth
            element.cachedResolvedViewportH = viewportHeight
            element.cachedResolvedElementInlineRev = element.inlineStyleRevision
        }
        return resolved
    }

    private data class InlineCompiledParts(
        val staticStyle: ComponentStyle,
        val deferredDecls: List<WebDeferredVarDecl>,
        val customProps: Map<String, String>,
        val extraDecls: Map<String, String>,
        val extraImportant: Set<String>
    ) {
        companion object {
            val EMPTY = InlineCompiledParts(ComponentStyle(), emptyList(), emptyMap(), emptyMap(), emptySet())
        }
    }

    private fun obtainCompiledInlineDeclarations(element: WebDomElement): InlineCompiledParts {
        if (element.inlineStyleMap.isEmpty()) return InlineCompiledParts.EMPTY
        val rev = element.inlineStyleRevision
        if (element.cachedInlineCompileRevision == rev &&
            element.cachedInlineStaticStyle != null
        ) {
            return InlineCompiledParts(
                staticStyle = element.cachedInlineStaticStyle!!,
                deferredDecls = element.cachedInlineDeferredDecls.orEmpty(),
                customProps = element.cachedInlineCustomProps.orEmpty(),
                extraDecls = element.cachedInlineExtraDecls.orEmpty(),
                extraImportant = element.cachedInlineExtraImportant.orEmpty()
            )
        }
        val staticStyle = ComponentStyle()
        val deferred = ArrayList<WebDeferredVarDecl>()
        val custom = LinkedHashMap<String, String>()
        val extra = LinkedHashMap<String, String>()
        val extraImp = LinkedHashSet<String>()

        for ((k, v) in element.inlineStyleMap) {
            if (k.startsWith("--")) {
                custom[k] = v
                continue
            }
            val imp = k in element.inlineImportantProps
            val lowerV = v.lowercase()
            val needsDefer = v.contains("var(", ignoreCase = true) ||
                lowerV == "inherit" || lowerV == "initial" || lowerV == "unset" || lowerV == "revert" ||
                (lowerV.contains("currentcolor") && k != "color") ||
                v.contains("calc(", ignoreCase = true) || v.contains("min(", ignoreCase = true) ||
                v.contains("max(", ignoreCase = true) || v.contains("clamp(", ignoreCase = true)
            if (needsDefer) {
                deferred.add(
                    WebDeferredVarDecl(
                        propertyName = k,
                        cssProperty = CssProperty.fromCssName(k),
                        important = imp,
                        rawValue = v,
                        tokens = WebCssStylesheetCompiler.tokenizeVarExpression(v),
                        hasMathFunc = v.contains("calc(", ignoreCase = true) ||
                            v.contains("min(", ignoreCase = true) ||
                            v.contains("max(", ignoreCase = true) ||
                            v.contains("clamp(", ignoreCase = true)
                    )
                )
            } else {
                WebCssStylesheetCompiler.parseStaticDeclaration(staticStyle, extra, extraImp, k, v, imp)
            }
        }
        element.cachedInlineCompileRevision = rev
        element.cachedInlineStaticStyle = staticStyle
        element.cachedInlineDeferredDecls = deferred
        element.cachedInlineCustomProps = custom
        element.cachedInlineExtraDecls = extra
        element.cachedInlineExtraImportant = extraImp
        return InlineCompiledParts(staticStyle, deferred, custom, extra, extraImp)
    }

    fun computeStyle(
        element: WebDomElement,
        doc: WebDomDocument,
        viewportWidth: Int,
        viewportHeight: Int
    ): Map<String, String> = resolveComputedMap(element, viewportWidth, viewportHeight, pseudoElement = null)

    /**
     * Formats [WebResolvedElementStyle] lazily into CSSOM property strings ONLY when requested by
     * `window.getComputedStyle(...)` or DOM tests inspecting string maps.
     */
    fun resolveComputedMap(
        element: WebDomElement,
        viewportWidth: Int,
        viewportHeight: Int,
        pseudoElement: String? = null
    ): Map<String, String> {
        val resolved = resolveElementStyle(element, viewportWidth, viewportHeight, pseudoElement)
        val result = LinkedHashMap<String, String>()
        result.putAll(resolved.resolvedCustomProperties)

        val st = resolved.mergedStyle
        val rootFontSize = element.ownerDocument?.documentElement?.resolvedFontSizePx ?: 16f
        val fontSizePx = resolved.fontSizePx

        // Format typed ComponentStyle properties into standard CSS strings lazily
        formatTypedComponentStyleToMap(st, result, fontSizePx, rootFontSize, viewportWidth, viewportHeight)
        for ((ek, ev) in resolved.resolvedExtraProperties) {
            result[ek] = resolveCssVars(ev, resolved.resolvedCustomProperties)
        }
        result["font-size"] = formatPx(fontSizePx)

        normalizeComputedValues(
            element = element,
            map = result,
            fontSizePx = fontSizePx,
            rootFontSizePx = rootFontSize,
            viewportW = viewportWidth,
            viewportH = viewportHeight,
            isPseudo = pseudoElement != null
        )

        if (pseudoElement == null) {
            element.computedStyleSnapshot.clear()
            element.computedStyleSnapshot.putAll(result)
        }
        return result
    }

    private fun formatTypedComponentStyleToMap(
        st: ComponentStyle,
        out: MutableMap<String, String>,
        fontSizePx: Float,
        rootFontSize: Float,
        viewportW: Int,
        viewportH: Int
    ) {
        val ctx = CssResolveContext(
            parentFontSizePx = fontSizePx,
            rootFontSizePx = rootFontSize,
            referenceBasisPx = viewportW.toFloat(),
            viewportWidthPx = viewportW.toFloat(),
            viewportHeightPx = viewportH.toFloat()
        )
        fun lenStr(len: CssLength?, vBasis: Float? = null): String? {
            if (len == null) return null
            if (len.isAuto) return "auto"
            if (len.isNone) return "none"
            if (len.isNormal) return "normal"
            val lCtx = if (vBasis != null) ctx.copy(referenceBasisPx = vBasis) else ctx
            val px = len.resolvePx(lCtx)
            return if (px != null) formatPx(px) else formatCssLength(len)
        }

        if (st.hasProperty(CssProperty.DISPLAY)) st.display?.let { out["display"] = it.cssValue }
        if (st.hasProperty(CssProperty.POSITION)) st.position?.let { out["position"] = it.cssValue }
        if (st.hasProperty(CssProperty.VISIBILITY)) st.visibility?.let { out["visibility"] = it.cssValue }
        if (st.hasProperty(CssProperty.OPACITY)) st.opacity?.let {
            val r = (it * 1000f).roundToInt() / 1000f
            out["opacity"] = if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString()
        }
        if (st.hasProperty(CssProperty.COLOR)) st.color?.let { out["color"] = it.toCssRgbaString() }
        if (st.hasProperty(CssProperty.BACKGROUND_COLOR)) st.backgroundColor?.let { out["background-color"] = it.toCssRgbaString() }
        if (st.hasProperty(CssProperty.BACKGROUND_IMAGE)) st.backgroundImage?.let {
            out["background-image"] = when {
                it.isNone -> "none"
                it.gradient != null -> it.gradient!!.toCssString()
                !it.urlOrPath.isNullOrBlank() -> "url(\"${it.urlOrPath}\")"
                else -> "none"
            }
        }
        if (st.hasProperty(CssProperty.BACKGROUND_REPEAT)) st.backgroundRepeat?.let { out["background-repeat"] = it.cssValue }
        if (st.hasProperty(CssProperty.BACKGROUND_ATTACHMENT)) st.backgroundAttachment?.let { out["background-attachment"] = it.cssValue }
        if (st.hasProperty(CssProperty.BACKGROUND_CLIP)) st.backgroundClip?.let { out["background-clip"] = it.cssValue }
        if (st.hasProperty(CssProperty.BACKGROUND_ORIGIN)) st.backgroundOrigin?.let { out["background-origin"] = it.cssValue }
        if (st.hasProperty(CssProperty.BOX_SIZING)) st.boxSizing?.let { out["box-sizing"] = it.cssValue }
        if (st.hasProperty(CssProperty.FLOAT)) st.floatSide?.let { out["float"] = it.cssValue }
        if (st.hasProperty(CssProperty.CLEAR)) st.clearSide?.let { out["clear"] = it.cssValue }
        if (st.hasProperty(CssProperty.Z_INDEX)) st.zIndex?.let { out["z-index"] = it.toString() }
        if (st.hasProperty(CssProperty.FONT_FAMILY)) st.fontFamily?.let { ff ->
            out["font-family"] = ff.familyName ?: ff.genericFamily?.cssValue ?: "sans-serif"
        }
        if (st.hasProperty(CssProperty.FONT_WEIGHT)) {
            st.fontWeightNumeric?.let { out["font-weight"] = it.toString() }
                ?: st.fontWeight?.let { out["font-weight"] = it.numericWeight.toString() }
        }
        if (st.hasProperty(CssProperty.FONT_STYLE)) st.fontStyle?.let { out["font-style"] = it.cssValue }
        if (st.hasProperty(CssProperty.LINE_HEIGHT)) st.lineHeight?.let { lh ->
            out["line-height"] = if (lh.isNormal) "normal" else lenStr(lh) ?: "normal"
        }
        if (st.hasProperty(CssProperty.LETTER_SPACING)) lenStr(st.letterSpacing)?.let { out["letter-spacing"] = it }
        if (st.hasProperty(CssProperty.TEXT_ALIGN)) st.textAlign?.let { out["text-align"] = formatTextAlign(it.cssClass) }
        if (st.hasProperty(CssProperty.TEXT_DECORATION)) st.textDecoration?.let { out["text-decoration"] = it.cssValue }
        if (st.hasProperty(CssProperty.TEXT_TRANSFORM)) st.textTransform?.let {
            out["text-transform"] = when (it) {
                com.nexustools.genericui.enums.bootstrap.TextTransform.LOWERCASE -> "lowercase"
                com.nexustools.genericui.enums.bootstrap.TextTransform.UPPERCASE -> "uppercase"
                com.nexustools.genericui.enums.bootstrap.TextTransform.CAPITALIZE -> "capitalize"
                com.nexustools.genericui.enums.bootstrap.TextTransform.NONE -> "none"
            }
        }
        if (st.hasProperty(CssProperty.TEXT_OVERFLOW)) st.textOverflow?.let {
            out["text-overflow"] = when (it) {
                TextOverflow.ELLIPSIS -> "ellipsis"
                TextOverflow.NOWRAP -> "clip"
                else -> it.cssClass
            }
        }
        if (st.hasProperty(CssProperty.WHITE_SPACE)) st.whiteSpace?.let { out["white-space"] = it.cssValue }
        if (st.hasProperty(CssProperty.WORD_BREAK)) st.wordBreak?.let { out["word-break"] = it.cssValue }
        if (st.hasProperty(CssProperty.VERTICAL_ALIGN)) st.verticalAlign?.let { out["vertical-align"] = it.cssValue }
        if (st.hasProperty(CssProperty.TEXT_INDENT)) lenStr(st.textIndent)?.let { out["text-indent"] = it }

        lenStr(st.width)?.let { out["width"] = it }
        lenStr(st.height, viewportH.toFloat())?.let { out["height"] = it }
        lenStr(st.minWidth)?.let { out["min-width"] = it }
        lenStr(st.minHeight, viewportH.toFloat())?.let { out["min-height"] = it }
        lenStr(st.maxWidth)?.let { out["max-width"] = it }
        lenStr(st.maxHeight, viewportH.toFloat())?.let { out["max-height"] = it }
        lenStr(st.top, viewportH.toFloat())?.let { out["top"] = it }
        lenStr(st.right)?.let { out["right"] = it }
        lenStr(st.bottom, viewportH.toFloat())?.let { out["bottom"] = it }
        lenStr(st.left)?.let { out["left"] = it }

        (lenStr(st.marginTop) ?: lenStr(st.margin?.top))?.let { out["margin-top"] = it }
        (lenStr(st.marginRight) ?: lenStr(st.margin?.right))?.let { out["margin-right"] = it }
        (lenStr(st.marginBottom) ?: lenStr(st.margin?.bottom))?.let { out["margin-bottom"] = it }
        (lenStr(st.marginLeft) ?: lenStr(st.margin?.left))?.let { out["margin-left"] = it }

        (lenStr(st.paddingTop) ?: lenStr(st.padding?.top))?.let { out["padding-top"] = it }
        (lenStr(st.paddingRight) ?: lenStr(st.padding?.right))?.let { out["padding-right"] = it }
        (lenStr(st.paddingBottom) ?: lenStr(st.padding?.bottom))?.let { out["padding-bottom"] = it }
        (lenStr(st.paddingLeft) ?: lenStr(st.padding?.left))?.let { out["padding-left"] = it }

        (lenStr(st.borderTopWidth) ?: lenStr(st.borderWidth?.top))?.let { out["border-top-width"] = it }
        (lenStr(st.borderRightWidth) ?: lenStr(st.borderWidth?.right))?.let { out["border-right-width"] = it }
        (lenStr(st.borderBottomWidth) ?: lenStr(st.borderWidth?.bottom))?.let { out["border-bottom-width"] = it }
        (lenStr(st.borderLeftWidth) ?: lenStr(st.borderWidth?.left))?.let { out["border-left-width"] = it }

        (st.borderTopStyle ?: st.borderStyle)?.let { out["border-top-style"] = it.cssValue }
        (st.borderRightStyle ?: st.borderStyle)?.let { out["border-right-style"] = it.cssValue }
        (st.borderBottomStyle ?: st.borderStyle)?.let { out["border-bottom-style"] = it.cssValue }
        (st.borderLeftStyle ?: st.borderStyle)?.let { out["border-left-style"] = it.cssValue }

        (st.borderTopColor ?: st.borderColor)?.let { out["border-top-color"] = it.toCssRgbaString() }
        (st.borderRightColor ?: st.borderColor)?.let { out["border-right-color"] = it.toCssRgbaString() }
        (st.borderBottomColor ?: st.borderColor)?.let { out["border-bottom-color"] = it.toCssRgbaString() }
        (st.borderLeftColor ?: st.borderColor)?.let { out["border-left-color"] = it.toCssRgbaString() }

        st.borderRadius?.let { br ->
            lenStr(br.topLeft)?.let {
                out["border-radius"] = it
                out["border-top-left-radius"] = it
            }
            lenStr(br.topRight)?.let { out["border-top-right-radius"] = it }
            lenStr(br.bottomRight)?.let { out["border-bottom-right-radius"] = it }
            lenStr(br.bottomLeft)?.let { out["border-bottom-left-radius"] = it }
        }
        lenStr(st.outlineWidth)?.let { out["outline-width"] = it }
        st.outlineStyle?.let { out["outline-style"] = it.cssValue }
        st.outlineColor?.let { out["outline-color"] = it.toCssRgbaString() }
        lenStr(st.outlineOffset)?.let { out["outline-offset"] = it }

        st.flexDirection?.let {
            out["flex-direction"] = it.cssClass.removePrefix("flex-")
        }
        st.flexWrap?.let {
            out["flex-wrap"] = it.cssClass.removePrefix("flex-")
        }
        st.justifyContent?.let {
            out["justify-content"] = when (it) {
                com.nexustools.genericui.enums.bootstrap.JustifyContent.START -> "flex-start"
                com.nexustools.genericui.enums.bootstrap.JustifyContent.END -> "flex-end"
                com.nexustools.genericui.enums.bootstrap.JustifyContent.CENTER -> "center"
                com.nexustools.genericui.enums.bootstrap.JustifyContent.BETWEEN -> "space-between"
                com.nexustools.genericui.enums.bootstrap.JustifyContent.AROUND -> "space-around"
                com.nexustools.genericui.enums.bootstrap.JustifyContent.EVENLY -> "space-evenly"
            }
        }
        st.alignItems?.let {
            out["align-items"] = when (it) {
                com.nexustools.genericui.enums.bootstrap.AlignItems.START -> "flex-start"
                com.nexustools.genericui.enums.bootstrap.AlignItems.END -> "flex-end"
                com.nexustools.genericui.enums.bootstrap.AlignItems.CENTER -> "center"
                com.nexustools.genericui.enums.bootstrap.AlignItems.BASELINE -> "baseline"
                com.nexustools.genericui.enums.bootstrap.AlignItems.STRETCH -> "stretch"
            }
        }
        st.alignSelf?.let {
            out["align-self"] = when (it) {
                com.nexustools.genericui.enums.bootstrap.AlignSelf.AUTO -> "auto"
                com.nexustools.genericui.enums.bootstrap.AlignSelf.START -> "flex-start"
                com.nexustools.genericui.enums.bootstrap.AlignSelf.END -> "flex-end"
                com.nexustools.genericui.enums.bootstrap.AlignSelf.CENTER -> "center"
                com.nexustools.genericui.enums.bootstrap.AlignSelf.BASELINE -> "baseline"
                com.nexustools.genericui.enums.bootstrap.AlignSelf.STRETCH -> "stretch"
            }
        }
        st.alignContent?.let { out["align-content"] = it.cssValue }
        st.flexGrow?.let { out["flex-grow"] = if (it == it.toInt().toFloat()) it.toInt().toString() else it.toString() }
        st.flexShrink?.let { out["flex-shrink"] = if (it == it.toInt().toFloat()) it.toInt().toString() else it.toString() }
        lenStr(st.flexBasis)?.let { out["flex-basis"] = it }
        st.order?.let { out["order"] = it.toString() }
        lenStr(st.gap)?.let { out["gap"] = it }
        lenStr(st.rowGap)?.let { out["row-gap"] = it }
        lenStr(st.columnGap)?.let { out["column-gap"] = it }

        st.overflow?.let { out["overflow"] = it.cssClass.removePrefix("overflow-") }
        st.overflowX?.let { out["overflow-x"] = it.cssClass.removePrefix("overflow-") }
        st.overflowY?.let { out["overflow-y"] = it.cssClass.removePrefix("overflow-") }

        st.pointerEvents?.let { out["pointer-events"] = it.cssValue }
        st.userSelect?.let { out["user-select"] = it.cssValue }
        st.objectFit?.let {
            out["object-fit"] = when (it) {
                ObjectFit.CONTAIN -> "contain"
                ObjectFit.COVER -> "cover"
                ObjectFit.FILL -> "fill"
                ObjectFit.SCALE_DOWN -> "scale-down"
                ObjectFit.NONE -> "none"
            }
        }
        st.listStyleType?.let { out["list-style-type"] = it.cssValue }
        st.borderCollapse?.let { out["border-collapse"] = it.cssValue }
        lenStr(st.borderSpacing)?.let { out["border-spacing"] = it }
        st.transform?.let { tr -> out["transform"] = formatCssTransform(tr) }
        st.boxShadow?.let { sl -> out["box-shadow"] = formatCssShadowList(sl, includeSpread = true) }
        st.textShadow?.let { sl -> out["text-shadow"] = formatCssShadowList(sl, includeSpread = false) }

        st.transitionProperties?.takeIf { it.isNotEmpty() }?.let { list ->
            out["transition-property"] = list.joinToString(", ") { formatTransitionProperty(it) }
        }
        st.transitionDurations?.takeIf { it.isNotEmpty() }?.let { list ->
            out["transition-duration"] = list.joinToString(", ") { formatCssLength(it) }
        }
        st.transitionTimingFunctions?.takeIf { it.isNotEmpty() }?.let { list ->
            out["transition-timing-function"] = list.joinToString(", ") { formatTimingFunction(it) }
        }
        st.transitionDelays?.takeIf { it.isNotEmpty() }?.let { list ->
            out["transition-delay"] = list.joinToString(", ") { formatCssLength(it) }
        }
        st.transitions?.takeIf { it.isNotEmpty() }?.let { list ->
            out["transition"] = list.joinToString(", ") { tr ->
                "${formatTransitionProperty(tr.property)} ${formatCssLength(tr.duration)} ${formatTimingFunction(tr.timingFunction)} ${formatCssLength(tr.delay)}"
            }
            if (!out.containsKey("transition-property")) {
                out["transition-property"] = list.joinToString(", ") { formatTransitionProperty(it.property) }
            }
            if (!out.containsKey("transition-duration")) {
                out["transition-duration"] = list.joinToString(", ") { formatCssLength(it.duration) }
            }
            if (!out.containsKey("transition-timing-function")) {
                out["transition-timing-function"] = list.joinToString(", ") { formatTimingFunction(it.timingFunction) }
            }
            if (!out.containsKey("transition-delay")) {
                out["transition-delay"] = list.joinToString(", ") { formatCssLength(it.delay) }
            }
        }

        st.animationNames?.takeIf { it.isNotEmpty() }?.let { list ->
            out["animation-name"] = list.joinToString(", ")
        }
        st.animationDurations?.takeIf { it.isNotEmpty() }?.let { list ->
            out["animation-duration"] = list.joinToString(", ") { formatCssLength(it) }
        }
        st.animationTimingFunctions?.takeIf { it.isNotEmpty() }?.let { list ->
            out["animation-timing-function"] = list.joinToString(", ") { formatTimingFunction(it) }
        }
        st.animationDelays?.takeIf { it.isNotEmpty() }?.let { list ->
            out["animation-delay"] = list.joinToString(", ") { formatCssLength(it) }
        }
        st.animationIterationCounts?.takeIf { it.isNotEmpty() }?.let { list ->
            out["animation-iteration-count"] = list.joinToString(", ") { formatIterationCount(it) }
        }
        st.animationDirections?.takeIf { it.isNotEmpty() }?.let { list ->
            out["animation-direction"] = list.joinToString(", ") { it.cssValue }
        }
        st.animationFillModes?.takeIf { it.isNotEmpty() }?.let { list ->
            out["animation-fill-mode"] = list.joinToString(", ") { it.cssValue }
        }
        st.animationPlayStates?.takeIf { it.isNotEmpty() }?.let { list ->
            out["animation-play-state"] = list.joinToString(", ") { it.cssValue }
        }
        st.animations?.takeIf { it.isNotEmpty() }?.let { list ->
            out["animation"] = list.joinToString(", ") { a ->
                "${a.name} ${formatCssLength(a.duration)} ${formatTimingFunction(a.timingFunction)} ${formatCssLength(a.delay)} ${formatIterationCount(a.iterationCount)} ${a.direction.cssValue} ${a.fillMode.cssValue} ${a.playState.cssValue}"
            }
            if (!out.containsKey("animation-name")) {
                out["animation-name"] = list.joinToString(", ") { it.name }
            }
            if (!out.containsKey("animation-duration")) {
                out["animation-duration"] = list.joinToString(", ") { formatCssLength(it.duration) }
            }
            if (!out.containsKey("animation-timing-function")) {
                out["animation-timing-function"] = list.joinToString(", ") { formatTimingFunction(it.timingFunction) }
            }
            if (!out.containsKey("animation-delay")) {
                out["animation-delay"] = list.joinToString(", ") { formatCssLength(it.delay) }
            }
            if (!out.containsKey("animation-iteration-count")) {
                out["animation-iteration-count"] = list.joinToString(", ") { formatIterationCount(it.iterationCount) }
            }
            if (!out.containsKey("animation-direction")) {
                out["animation-direction"] = list.joinToString(", ") { it.direction.cssValue }
            }
            if (!out.containsKey("animation-fill-mode")) {
                out["animation-fill-mode"] = list.joinToString(", ") { it.fillMode.cssValue }
            }
            if (!out.containsKey("animation-play-state")) {
                out["animation-play-state"] = list.joinToString(", ") { it.playState.cssValue }
            }
        }
    }

    private fun formatFloatTrim(value: Float): String {
        val rounded = (value * 1000f).roundToInt() / 1000f
        return if (rounded == rounded.toInt().toFloat()) rounded.toInt().toString() else rounded.toString()
    }

    private fun formatCssTransform(transform: CssTransform): String {
        if (transform.isIdentity || transform.operations.isEmpty()) return "none"
        return transform.operations.joinToString(" ") { op ->
            when (op) {
                is CssTransformOp.Translate -> "translate(${formatCssLength(op.x)}, ${formatCssLength(op.y)})"
                is CssTransformOp.Scale -> "scale(${formatFloatTrim(op.x)}, ${formatFloatTrim(op.y)})"
                is CssTransformOp.Rotate -> "rotate(${formatCssLength(op.angle)})"
                is CssTransformOp.Skew -> "skew(${formatCssLength(op.x)}, ${formatCssLength(op.y)})"
                is CssTransformOp.Matrix -> "matrix(${formatFloatTrim(op.a)}, ${formatFloatTrim(op.b)}, ${formatFloatTrim(op.c)}, ${formatFloatTrim(op.d)}, ${formatFloatTrim(op.e)}, ${formatFloatTrim(op.f)})"
            }
        }
    }

    private fun formatCssShadowList(shadowList: CssShadowList, includeSpread: Boolean): String {
        if (shadowList.isNone || shadowList.shadows.isEmpty()) return "none"
        return shadowList.shadows.joinToString(", ") { s ->
            buildString {
                if (s.inset) append("inset ")
                append(formatCssLength(s.offsetX)).append(' ')
                append(formatCssLength(s.offsetY)).append(' ')
                append(formatCssLength(s.blurRadius))
                if (includeSpread) {
                    append(' ').append(formatCssLength(s.spreadRadius))
                }
                append(' ').append(s.color.toCssRgbaString())
            }
        }
    }

    private fun formatTransitionProperty(tp: CssTransitionProperty): String = when (tp) {
        is CssTransitionProperty.All -> "all"
        is CssTransitionProperty.None -> "none"
        is CssTransitionProperty.Property -> tp.property.cssName
    }

    private fun formatTimingFunction(tf: CssTimingFunction): String = when {
        tf.isLinear -> "linear"
        tf == CssTimingFunction.EASE -> "ease"
        tf == CssTimingFunction.EASE_IN -> "ease-in"
        tf == CssTimingFunction.EASE_OUT -> "ease-out"
        tf == CssTimingFunction.EASE_IN_OUT -> "ease-in-out"
        else -> "cubic-bezier(${formatFloatTrim(tf.x1)}, ${formatFloatTrim(tf.y1)}, ${formatFloatTrim(tf.x2)}, ${formatFloatTrim(tf.y2)})"
    }

    private fun formatIterationCount(ic: CssIterationCount): String = when (ic) {
        is CssIterationCount.Infinite -> "infinite"
        is CssIterationCount.Finite -> formatFloatTrim(ic.count)
    }

    private fun formatTextAlign(cssClass: String): String = when (cssClass) {
        "text-start" -> "start"
        "text-end" -> "end"
        "text-center" -> "center"
        "text-justify" -> "justify"
        else -> "start"
    }

    fun resolveCssValue(
        prop: String,
        rawValue: String,
        scopeVars: Map<String, String>,
        fontSizePx: Float = 16f,
        rootFontSizePx: Float = 16f,
        viewportWidth: Int = 1024,
        viewportHeight: Int = 768,
        parentElement: WebDomElement? = null
    ): String {
        val substituted = resolveCssVars(rawValue, scopeVars)
        val lowerProp = prop.lowercase()
        val lowerVal = substituted.lowercase()
        if (!lowerVal.contains("calc(") &&
            !lowerVal.contains("min(") &&
            !lowerVal.contains("max(") &&
            !lowerVal.contains("clamp(")
        ) {
            return substituted
        }
        val isVertical = lowerProp == "height" ||
            lowerProp == "min-height" ||
            lowerProp == "max-height" ||
            lowerProp == "top" ||
            lowerProp == "bottom" ||
            lowerProp == "margin-top" ||
            lowerProp == "margin-bottom" ||
            lowerProp == "padding-top" ||
            lowerProp == "padding-bottom" ||
            lowerProp == "row-gap"
        val percentBasis = if (isVertical) {
            parentElement?.cachedLayoutHeight?.takeIf { it > 0.0 }?.toFloat() ?: viewportHeight.toFloat()
        } else {
            parentElement?.cachedLayoutWidth?.takeIf { it > 0.0 }?.toFloat() ?: viewportWidth.toFloat()
        }
        val isUnitlessNumberProp = lowerProp == "opacity" ||
            lowerProp == "z-index" ||
            lowerProp == "flex-grow" ||
            lowerProp == "flex-shrink" ||
            lowerProp == "order" ||
            lowerProp == "line-height" ||
            lowerProp == "font-weight"

        fun evalSingleToken(tok: String): String {
            val tl = tok.lowercase()
            if (!tl.startsWith("calc(") &&
                !tl.startsWith("min(") &&
                !tl.startsWith("max(") &&
                !tl.startsWith("clamp(")
            ) {
                return tok
            }
            val evaluated = WebCssMathEvaluator.evaluateLengthPx(
                rawValue = tok,
                fontSizePx = fontSizePx,
                rootFontSizePx = rootFontSizePx,
                percentBasePx = percentBasis,
                viewportWidthPx = viewportWidth.toFloat(),
                viewportHeightPx = viewportHeight.toFloat()
            ) ?: return tok
            return if (isUnitlessNumberProp) {
                val rounded = (evaluated * 1000f).roundToInt() / 1000f
                if (rounded == rounded.toInt().toFloat()) rounded.toInt().toString() else rounded.toString()
            } else {
                formatPx(evaluated)
            }
        }

        val trimmed = substituted.trim()
        if ((lowerVal.startsWith("calc(") || lowerVal.startsWith("min(") || lowerVal.startsWith("max(") || lowerVal.startsWith("clamp(")) &&
            trimmed.endsWith(")") && findMatchingParen(trimmed, trimmed.indexOf('(')) == trimmed.lastIndex
        ) {
            return evalSingleToken(trimmed)
        }
        return splitSpaceTokens(trimmed).joinToString(" ") { evalSingleToken(it) }
    }

    fun getResolvedInlineStyleWithVars(element: WebDomElement): String {
        val merged = LinkedHashMap<String, String>()
        val parentVars = element.computedStyleSnapshot.filterKeys { it.startsWith("--") }
        val resolved = element.computedStyleSnapshot
        for ((k, v) in element.inlineStyleMap) {
            merged[k] = resolveCssVars(v, resolved.ifEmpty { parentVars })
        }
        return buildString {
            merged.entries.forEachIndexed { idx, (k, v) ->
                if (idx > 0) append("; ")
                append(k).append(": ").append(v)
                if (k in element.inlineImportantProps) append(" !important")
            }
        }
    }

    fun hasKeyframe(name: String): Boolean = name in keyframesRegistry

    fun sampleKeyframeDeclarations(name: String, progress: Float): Map<String, String> {
        val stops = keyframesRegistry[name] ?: return emptyMap()
        if (stops.isEmpty()) return emptyMap()
        val p = progress.coerceIn(0f, 1f)
        val ordered = stops.sortedBy { it.offsetFraction }
        var before = ordered.first()
        var after = ordered.last()
        for (i in ordered.indices) {
            if (ordered[i].offsetFraction <= p) before = ordered[i]
            if (ordered[i].offsetFraction >= p) {
                after = ordered[i]
                break
            }
        }
        if (before === after || after.offsetFraction == before.offsetFraction) {
            return before.declarations
        }
        val localT = ((p - before.offsetFraction) / (after.offsetFraction - before.offsetFraction)).coerceIn(0f, 1f)
        val out = LinkedHashMap<String, String>()
        val keys = (before.declarations.keys + after.declarations.keys).toSet()
        for (k in keys) {
            val fromV = before.declarations[k]
            val toV = after.declarations[k]
            if (fromV != null && toV != null) {
                val fPx = WebCssMathEvaluator.evaluateLengthPx(fromV)
                val tPx = WebCssMathEvaluator.evaluateLengthPx(toV)
                if (fPx != null && tPx != null && (fromV.endsWith("px") || toV.endsWith("px") || fromV == "0" || toV == "0")) {
                    out[k] = formatPx(fPx + (tPx - fPx) * localT)
                } else {
                    val fNum = fromV.toFloatOrNull()
                    val tNum = toV.toFloatOrNull()
                    if (fNum != null && tNum != null) {
                        out[k] = (fNum + (tNum - fNum) * localT).toString()
                    } else {
                        out[k] = if (localT < 0.5f) fromV else toV
                    }
                }
            } else {
                out[k] = toV ?: fromV.orEmpty()
            }
        }
        return out
    }

    private fun formatKeyframeStopDeclarations(stop: WebCompiledKeyframeStop): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        formatTypedComponentStyleToMap(stop.staticStyle, out, 16f, 16f, 1024, 768)
        for (d in stop.deferredDecls) {
            out[d.propertyName] = d.rawValue
        }
        out.putAll(stop.extraDecls)
        return out
    }

    private fun mergeIndividualCornerRadii(style: ComponentStyle, extraProps: Map<String, String>) {
        val tl = extraProps["border-top-left-radius"]?.let { CssLength.parse(it) }
        val tr = extraProps["border-top-right-radius"]?.let { CssLength.parse(it) }
        val br = extraProps["border-bottom-right-radius"]?.let { CssLength.parse(it) }
        val bl = extraProps["border-bottom-left-radius"]?.let { CssLength.parse(it) }
        if (tl != null || tr != null || br != null || bl != null) {
            val cur = style.borderRadius ?: CssCornerRadii.ZERO
            style.borderRadius = CssCornerRadii(
                topLeft = tl ?: cur.topLeft,
                topRight = tr ?: cur.topRight,
                bottomRight = br ?: cur.bottomRight,
                bottomLeft = bl ?: cur.bottomLeft
            )
        }
    }

    private fun resolveContentAttr(rawContent: String, element: WebDomElement): String {
        val attrRegex = Regex("""attr\(\s*([A-Za-z_:][A-Za-z0-9_.:-]*)\s*\)""", RegexOption.IGNORE_CASE)
        val replaced = attrRegex.replace(rawContent) { m ->
            val attrName = m.groupValues[1]
            val attrVal = element.getAttribute(attrName).orEmpty().replace("\"", "\\\"")
            "\"$attrVal\""
        }
        val sb = StringBuilder()
        var i = 0
        while (i < replaced.length) {
            val c = replaced[i]
            if (c == '"' || c == '\'') {
                var j = i + 1
                while (j < replaced.length) {
                    if (replaced[j] == '\\' && j + 1 < replaced.length) {
                        sb.append(replaced[j + 1])
                        j += 2
                        continue
                    }
                    if (replaced[j] == c) break
                    sb.append(replaced[j])
                    j++
                }
                i = j + 1
            } else {
                i++
            }
        }
        return if (sb.isNotEmpty() || replaced.contains('"') || replaced.contains('\'')) {
            "\"${sb.toString().replace("\"", "\\\"")}\""
        } else {
            replaced
        }
    }

    private fun collectShadowStyleText(shadowRoot: WebDomShadowRoot): String = buildString {
        fun walk(n: WebDomNode) {
            if (n is WebDomElement && n.lowerTagName == "style") {
                append(n.textContent).append('\n')
            } else {
                for (c in n.childNodes) walk(c)
            }
        }
        walk(shadowRoot)
        for (adopted in shadowRoot.adoptedStyleSheets) {
            if (!adopted.disabled) {
                append(adopted.serializeCssText()).append('\n')
            }
        }
    }

    private fun matchesContainerQuery(
        element: WebDomElement,
        rawContainerQuery: String,
        viewportWidth: Int,
        viewportHeight: Int
    ): Boolean {
        val parts = rawContainerQuery.split("&&")
        for (part in parts) {
            val trimmed = part.trim()
            if (trimmed.isEmpty()) continue
            val parenIdx = trimmed.indexOf('(')
            val targetName = if (parenIdx > 0) trimmed.substring(0, parenIdx).trim().takeIf { it.isNotEmpty() } else null
            val queryExpr = if (parenIdx >= 0) trimmed.substring(parenIdx).trim() else trimmed

            var containerEl: WebDomElement? = element.parentElement
            while (containerEl != null) {
                val cStyle = containerEl.cachedResolvedElementStyle?.resolvedExtraProperties
                val cType = cStyle?.get("container-type")?.lowercase()
                    ?: cStyle?.get("container")?.lowercase()
                    ?: containerEl.inlineStyleMap["container-type"]?.lowercase()
                val hasContainment = cType != null && (cType.contains("inline-size") || cType.contains("size"))
                if (hasContainment) {
                    if (targetName == null) break
                    val cName = cStyle?.get("container-name") ?: containerEl.inlineStyleMap["container-name"]
                    if (cName != null && cName.split(' ').any { it.equals(targetName, ignoreCase = true) }) break
                }
                containerEl = containerEl.parentElement
            }
            if (containerEl == null) return false
            val cw = containerEl.cachedLayoutWidth.roundToInt().takeIf { it > 0 } ?: viewportWidth
            val ch = containerEl.cachedLayoutHeight.roundToInt().takeIf { it > 0 } ?: viewportHeight
            if (!WebCssMediaL4Evaluator.matches(queryExpr, cw, ch)) return false
        }
        return true
    }

    private fun copySingleTypedProperty(
        src: ComponentStyle,
        dst: ComponentStyle,
        prop: CssProperty,
        important: Boolean = false
    ) {
        fun set(block: ComponentStyle.() -> Unit) {
            if (important) dst.important(block) else dst.update(block)
        }
        when (prop) {
            CssProperty.COLOR -> set { color = src.color }
            CssProperty.FONT_FAMILY -> set { fontFamily = src.fontFamily }
            CssProperty.FONT_SIZE -> set { fontSize = src.fontSize }
            CssProperty.FONT_WEIGHT -> set {
                fontWeight = src.fontWeight
                fontWeightNumeric = src.fontWeightNumeric
            }
            CssProperty.FONT_STYLE -> set { fontStyle = src.fontStyle }
            CssProperty.LINE_HEIGHT -> set { lineHeight = src.lineHeight }
            CssProperty.LETTER_SPACING -> set { letterSpacing = src.letterSpacing }
            CssProperty.TEXT_ALIGN -> set { textAlign = src.textAlign }
            CssProperty.TEXT_INDENT -> set { textIndent = src.textIndent }
            CssProperty.TEXT_TRANSFORM -> set { textTransform = src.textTransform }
            CssProperty.WHITE_SPACE -> set { whiteSpace = src.whiteSpace }
            CssProperty.VISIBILITY -> set { visibility = src.visibility }
            CssProperty.CURSOR -> set { cursor = src.cursor }
            CssProperty.POINTER_EVENTS -> set { pointerEvents = src.pointerEvents }
            CssProperty.LIST_STYLE_TYPE -> set { listStyleType = src.listStyleType }
            CssProperty.BORDER_COLLAPSE -> set { borderCollapse = src.borderCollapse }
            CssProperty.BORDER_SPACING -> set { borderSpacing = src.borderSpacing }
            CssProperty.BACKGROUND_COLOR -> set { backgroundColor = src.backgroundColor }
            CssProperty.DISPLAY -> set { display = src.display }
            CssProperty.POSITION -> set { position = src.position }
            CssProperty.OPACITY -> set { opacity = src.opacity }
            CssProperty.WIDTH -> set { width = src.width }
            CssProperty.HEIGHT -> set { height = src.height }
            CssProperty.BORDER_RADIUS -> set { borderRadius = src.borderRadius }
            else -> Unit
        }
    }

    private fun clearSingleTypedProperty(dst: ComponentStyle, prop: CssProperty) {
        dst.update {
            when (prop) {
                CssProperty.COLOR -> color = null
                CssProperty.BACKGROUND_COLOR -> backgroundColor = null
                CssProperty.OPACITY -> opacity = null
                CssProperty.WIDTH -> width = null
                CssProperty.HEIGHT -> height = null
                CssProperty.FONT_SIZE -> fontSize = null
                CssProperty.FONT_WEIGHT -> {
                    fontWeight = null
                    fontWeightNumeric = null
                }
                CssProperty.BORDER_RADIUS -> borderRadius = null
                else -> Unit
            }
        }
    }

    private fun normalizeComputedValues(
        element: WebDomElement,
        map: MutableMap<String, String>,
        fontSizePx: Float,
        rootFontSizePx: Float,
        viewportW: Int,
        viewportH: Int,
        isPseudo: Boolean
    ) {
        setDefault(map, "display", "inline")
        setDefault(map, "position", "static")
        setDefault(map, "box-sizing", "content-box")
        setDefault(map, "visibility", "visible")
        setDefault(map, "opacity", "1")
        setDefault(map, "z-index", "auto")
        setDefault(map, "color", "rgb(0, 0, 0)")
        setDefault(map, "background-color", "rgba(0, 0, 0, 0)")
        setDefault(map, "background-image", "none")
        setDefault(map, "font-weight", "400")
        setDefault(map, "overflow", "visible")
        setDefault(map, "text-indent", "0px")
        setDefault(map, "flex-grow", "0")
        setDefault(map, "flex-shrink", "1")
        setDefault(map, "order", "0")

        for (colorProp in listOf("color", "background-color", "border-top-color", "border-right-color", "border-bottom-color", "border-left-color", "border-color")) {
            map[colorProp]?.let { map[colorProp] = normalizeColorToCss(it) }
        }

        if (map["font-weight"].equals("bold", ignoreCase = true)) map["font-weight"] = "700"
        if (map["font-weight"].equals("normal", ignoreCase = true)) map["font-weight"] = "400"

        for (lenProp in listOf(
            "margin-top", "margin-right", "margin-bottom", "margin-left",
            "padding-top", "padding-right", "padding-bottom", "padding-left",
            "border-top-width", "border-right-width", "border-bottom-width", "border-left-width",
            "border-radius", "border-top-left-radius", "border-top-right-radius",
            "border-bottom-right-radius", "border-bottom-left-radius",
            "outline-width", "text-indent", "letter-spacing",
            "gap", "row-gap", "column-gap", "top", "left", "right", "bottom"
        )) {
            val v = map[lenProp]
            if (v != null && !v.equals("auto", ignoreCase = true)) {
                val px = WebCssMathEvaluator.evaluateLengthPx(v, fontSizePx, rootFontSizePx, 0f, viewportW.toFloat(), viewportH.toFloat())
                if (px != null) map[lenProp] = formatPx(px)
            } else if (v == null && (lenProp.startsWith("margin-") || lenProp.startsWith("padding-") || lenProp.startsWith("border-"))) {
                map[lenProp] = "0px"
            }
        }

        if (!isPseudo && element.cachedLayoutWidth > 0.0 && (map["width"] == null || map["width"] == "auto" || map["width"]?.endsWith("%") == true || map["width"]?.startsWith("calc(") == true)) {
            map["width"] = formatPx(element.cachedLayoutWidth.toFloat())
        } else {
            map["width"]?.let { w ->
                val px = WebCssMathEvaluator.evaluateLengthPx(w, fontSizePx, rootFontSizePx, viewportW.toFloat(), viewportW.toFloat(), viewportH.toFloat())
                if (px != null) map["width"] = formatPx(px)
            } ?: run { map["width"] = "auto" }
        }
        if (!isPseudo && element.cachedLayoutHeight > 0.0 && (map["height"] == null || map["height"] == "auto" || map["height"]?.endsWith("%") == true || map["height"]?.startsWith("calc(") == true)) {
            map["height"] = formatPx(element.cachedLayoutHeight.toFloat())
        } else {
            map["height"]?.let { h ->
                val px = WebCssMathEvaluator.evaluateLengthPx(h, fontSizePx, rootFontSizePx, viewportH.toFloat(), viewportW.toFloat(), viewportH.toFloat())
                if (px != null) map["height"] = formatPx(px)
            } ?: run { map["height"] = "auto" }
        }
    }

    fun normalizeColorToCss(raw: String): String {
        val t = raw.trim().lowercase()
        NAMED_COLORS[t]?.let { return it }
        if (t.startsWith("rgb(") || t.startsWith("rgba(")) {
            val parsed = RgbaColor.fromCss(raw) ?: return raw.trim()
            return if (parsed.a >= 255) {
                "rgb(${parsed.r}, ${parsed.g}, ${parsed.b})"
            } else {
                val alphaRounded = ((parsed.a / 255f) * 1000f).roundToInt() / 1000f
                "rgba(${parsed.r}, ${parsed.g}, ${parsed.b}, $alphaRounded)"
            }
        }
        val hex = WebCssStylesheetCompiler.parseCssColor(raw) ?: return raw.trim()
        return if (hex.a >= 255) {
            "rgb(${hex.r}, ${hex.g}, ${hex.b})"
        } else {
            val alphaRounded = ((hex.a / 255f) * 1000f).roundToInt() / 1000f
            "rgba(${hex.r}, ${hex.g}, ${hex.b}, $alphaRounded)"
        }
    }

    fun resolveCssVars(value: String, scopeVars: Map<String, String>, depth: Int = 0): String {
        if (depth > 16 || !value.contains("var(", ignoreCase = true)) return value
        return WebCssStylesheetCompiler.resolveVarTokens(
            WebCssStylesheetCompiler.tokenizeVarExpression(value),
            scopeVars,
            depth
        )
    }

    private fun splitSpaceTokens(raw: String): List<String> {
        val out = ArrayList<String>()
        var start = 0
        var depth = 0
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            when {
                c == '(' -> depth++
                c == ')' -> if (depth > 0) depth--
                c.isWhitespace() && depth == 0 -> {
                    val seg = raw.substring(start, i).trim()
                    if (seg.isNotEmpty()) out.add(seg)
                    start = i + 1
                }
            }
            i++
        }
        val tail = raw.substring(start).trim()
        if (tail.isNotEmpty()) out.add(tail)
        return out
    }

    private fun findMatchingParen(text: String, openParen: Int): Int {
        var depth = 0
        var i = openParen
        while (i < text.length) {
            when (text[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private fun setDefault(map: MutableMap<String, String>, key: String, value: String) {
        if (!map.containsKey(key) || map[key].isNullOrBlank()) {
            map[key] = value
        }
    }

    private fun findOwningShadowRoot(node: WebDomNode): WebDomShadowRoot? {
        var cur: WebDomNode? = node.parentNode
        while (cur != null) {
            if (cur is WebDomShadowRoot) return cur
            cur = cur.parentNode
        }
        return null
    }

    private fun formatCssLength(len: CssLength): String {
        val calcExpr = len.calc
        if (calcExpr != null) {
            return "calc(${formatCalcExpression(calcExpr)})"
        }
        if (len.unit.category == com.nexustools.genericui.enums.css.UnitCategory.KEYWORD) {
            return len.unit.symbol
        }
        val rounded = (len.value * 100f).roundToInt() / 100f
        val numStr = if (rounded == rounded.toInt().toFloat()) rounded.toInt().toString() else rounded.toString()
        return "$numStr${len.unit.symbol}"
    }

    private fun formatCalcExpression(expr: CalcExpression): String {
        return when (expr) {
            is CalcExpression.Literal -> formatCssLength(expr.length)
            is CalcExpression.BinaryOp -> {
                val opStr = when (expr.op) {
                    CalcOperator.ADD -> " + "
                    CalcOperator.SUBTRACT -> " - "
                    CalcOperator.MULTIPLY -> " * "
                    CalcOperator.DIVIDE -> " / "
                }
                "(${formatCalcExpression(expr.left)}$opStr${formatCalcExpression(expr.right)})"
            }
            is CalcExpression.Func -> {
                val fnName = when (expr.fn) {
                    CalcFunctionKind.MIN -> "min"
                    CalcFunctionKind.MAX -> "max"
                    CalcFunctionKind.CLAMP -> "clamp"
                }
                "$fnName(${expr.args.joinToString(", ") { formatCalcExpression(it) }})"
            }
        }
    }

    private fun formatPx(px: Float): String {
        val rounded = (px * 100f).roundToInt() / 100f
        return if (rounded == rounded.toInt().toFloat()) "${rounded.toInt()}px" else "${rounded}px"
    }
}
