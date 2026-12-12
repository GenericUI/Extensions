package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.TextOverflow
import com.nexustools.genericui.enums.css.CalcFunctionKind
import com.nexustools.genericui.enums.css.CalcOperator
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssVisibility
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
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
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

    internal class RuleBuckets(
        val idBuckets: Map<String, IntArray>,
        val classBuckets: Map<String, IntArray>,
        val tagBuckets: Map<String, IntArray>,
        val attrBuckets: Map<String, IntArray>,
        val universalBucket: IntArray
    ) {
        companion object {
            val EMPTY = RuleBuckets(emptyMap(), emptyMap(), emptyMap(), emptyMap(), IntArray(0))
        }
    }

    private data class AlienSheetCacheKey(
        val sourceSha256Hex: String,
        val importHashes: String,
        val scopeId: String?,
        val viewportWidth: Int,
        val viewportHeight: Int,
        val prefersDark: Boolean
    )

    private class AlienSheetProjection(
        val activeRulePairs: List<Pair<WebCompiledRule, WebCompiledSelector>>,
        val alienRules: List<CompiledStyleRule>,
        val keyframeStops: Map<String, List<KeyframeStop>>,
        val cssSheet: CssStyleSheet,
        val hasHasSelector: Boolean,
        val hasContainerQuery: Boolean = false
    )

    companion object {
        private val INHERITED_PROPERTIES = setOf(
            "color", "color-scheme", "font-family", "font-size", "font-weight", "font-style",
            "line-height", "text-align", "text-indent", "text-transform", "letter-spacing",
            "word-spacing", "white-space", "visibility", "cursor", "direction",
            "list-style-type", "border-collapse", "border-spacing", "pointer-events",
            "fill", "fill-opacity", "fill-rule", "stroke", "stroke-opacity", "stroke-width",
            "stroke-linecap", "stroke-linejoin", "stroke-miterlimit", "stroke-dasharray", "stroke-dashoffset"
        )

        private val CURRENT_COLOR_REGEX = Regex("currentcolor", RegexOption.IGNORE_CASE)

        /**
         * W3C SVG 2 / CSS Styling §3.2 presentation attributes mapped to CSS properties.
         * Applied as a UA-level author-overridable hint (specificity 0, before matched CSS rules)
         * after property inheritance, so explicit SVG presentation attributes like
         * `<path fill="#FF0033">` override inherited `fill` while CSS rules still override them.
         */
        private val SVG_PRESENTATION_ATTRIBUTES = setOf(
            "fill", "fill-opacity", "fill-rule",
            "stroke", "stroke-opacity", "stroke-width",
            "stroke-linecap", "stroke-linejoin", "stroke-miterlimit",
            "stroke-dasharray", "stroke-dashoffset",
            "opacity", "stop-color", "stop-opacity",
            "color", "display", "visibility", "pointer-events",
            "font-family", "font-size", "font-style", "font-weight",
            "text-anchor", "dominant-baseline", "alignment-baseline",
            "clip-rule", "clip-path", "mask", "filter"
        )
        private val SYSTEM_COLOR_REGEX = Regex(
            """\b(canvas|canvastext|field|fieldtext|buttonface|buttontext|linktext|visitedtext|activetext|highlight|highlighttext|graytext|mark|marktext)\b""",
            RegexOption.IGNORE_CASE
        )
        private val CSS_LENGTH_OR_PERCENT_UNIT_REGEX = Regex(
            """(?:\d|\.\d)\s*(?:px|rem|em|pt|pc|in|cm|mm|q|vw|vh|vmin|vmax|svw|svh|dvw|dvh|lvw|lvh|ch|ex|%)""",
            RegexOption.IGNORE_CASE
        )
        private val CSS_NON_PERCENT_LENGTH_UNIT_REGEX = Regex(
            """(?:\d|\.\d)\s*(?:px|rem|em|pt|pc|in|cm|mm|q|vw|vh|vmin|vmax|svw|svh|dvw|dvh|lvw|lvh|ch|ex|rlh|lh)\b""",
            RegexOption.IGNORE_CASE
        )
        private val PERCENT_LENGTH_PROPS = setOf(
            "padding-top", "padding-right", "padding-bottom", "padding-left",
            "margin-top", "margin-right", "margin-bottom", "margin-left",
            "width", "min-width", "max-width",
            "height", "min-height", "max-height",
            "top", "right", "bottom", "left", "flex-basis"
        )

        private const val BUCKET_ATTR: Byte = 4

        private const val INTERACTIVE_PSEUDO_MASK: Long =
            WebCompiledCompound.PSEUDO_HOVER or
                WebCompiledCompound.PSEUDO_FOCUS or
                WebCompiledCompound.PSEUDO_FOCUS_VISIBLE or
                WebCompiledCompound.PSEUDO_FOCUS_WITHIN or
                WebCompiledCompound.PSEUDO_ACTIVE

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

        private const val EXTENDED_PSEUDO_MASK: Long =
            WebCompiledCompound.PSEUDO_IN_RANGE or
                WebCompiledCompound.PSEUDO_OUT_OF_RANGE or
                WebCompiledCompound.PSEUDO_READ_WRITE or
                WebCompiledCompound.PSEUDO_READ_ONLY

        private val NON_EDITABLE_INPUT_TYPES = setOf(
            "hidden", "range", "color", "checkbox", "radio", "file", "submit", "reset", "button", "image"
        )
    }

    private val uaPrecompiled: PrecompiledStyleSheet = WebPrecompiledUaStyleSheet

    var scriptingEnabled: Boolean = true
    var prefersDarkColorScheme: Boolean = false
    var sheetEpoch: Long = 1L
        private set

    private var activeRules: List<ActiveRuleEntry> = emptyList()
    private var normalBuckets: RuleBuckets = RuleBuckets.EMPTY
    private var pseudoBuckets: RuleBuckets = RuleBuckets.EMPTY
    private val compiledKeyframes: LinkedHashMap<String, WebCompiledKeyframe> = LinkedHashMap()
    private val keyframesRegistry: LinkedHashMap<String, List<KeyframeStop>> = LinkedHashMap()
    private val registeredFontFaces: ArrayList<Map<String, String>> = ArrayList()
    private val registeredProperties: LinkedHashMap<String, Map<String, String>> = LinkedHashMap()
    private var allRegisteredDefaults: Map<String, String> = emptyMap()
    private var nonInheritedRegisteredKeys: Set<String> = emptySet()
    private var nonInheritedRegisteredDefaults: Map<String, String> = emptyMap()
    private val designModeDocuments: HashSet<WebDomDocument> = HashSet()
    private val alienSheetProjectionCache: LinkedHashMap<AlienSheetCacheKey, AlienSheetProjection> = LinkedHashMap()
    internal var alienSheetProjectionCacheHits: Int = 0
    internal var alienSheetProjectionCacheMisses: Int = 0
    private var anyContainerQuery: Boolean = false

    fun hasAnyContainerQueries(): Boolean = anyContainerQuery

    fun setDocumentDesignMode(doc: WebDomDocument, enabled: Boolean) {
        if (enabled) designModeDocuments.add(doc) else designModeDocuments.remove(doc)
    }

    fun clearDesignMode() {
        designModeDocuments.clear()
    }

    fun isDocumentInDesignMode(doc: WebDomDocument?): Boolean =
        doc != null && doc in designModeDocuments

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
        var anyHasSelector = false
        anyContainerQuery = false
        compiledKeyframes.clear()
        keyframesRegistry.clear()
        registeredFontFaces.clear()
        registeredProperties.clear()

        // 1. UA rules (lazily compiled once per process, filtered for viewport @media)
        var originCounter = 0
        for (rule in UA_COMPILED_SHEET.rules) {
            if (rule.mediaQuery != null && !WebCssMediaL4Evaluator.matches(rule.mediaQuery.rawHeader, viewportWidth, viewportHeight, prefersDark = prefersDarkColorScheme)) continue
            if (rule.containerQuery != null) {
                anyContainerQuery = true
            }
            for (sel in rule.selectors) {
                if (!anyHasSelector && sel.compounds.any { it.hasSelectorGroups.isNotEmpty() }) {
                    anyHasSelector = true
                }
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

        val validatedImports = HashMap<String, Boolean>()
        val importHashValidator: (WebCompiledImportRef) -> Boolean = { ref ->
            val cacheKey = "${ref.resolvedUrl}|${ref.contentSha256Hex}"
            validatedImports[cacheKey] ?: run {
                val ok = if (resourceLoader.isAbortedProvider?.invoke() == true) {
                    true
                } else {
                    val res = resourceLoader.loadSubresourceSync(ref.resolvedUrl, doc.url)
                    res.ok && WebCssEnumSchemaHash.sha256Hex(res.bytes) == ref.contentSha256Hex
                }
                validatedImports[cacheKey] = ok
                ok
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
                if (appendCompiledSheet(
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
                ) {
                    anyHasSelector = true
                }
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
                        if (appendCompiledSheet(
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
                        ) {
                            anyHasSelector = true
                        }
                    }
                }
                for (c in sr.childNodes) collectShadowSheets(c)
            }
            for (c in node.childNodes) collectShadowSheets(c)
        }
        doc.documentElement?.let { collectShadowSheets(it) }

        activeRules = collectedActive
        doc.hasAnyHasStyleRule = anyHasSelector
        rebuildRuleBuckets(collectedActive)
        rebuildRegisteredPropertyCaches()
        sheetEpoch++
        return compiledSheets
    }

    private fun rebuildRegisteredPropertyCaches() {
        if (registeredProperties.isEmpty()) {
            allRegisteredDefaults = emptyMap()
            nonInheritedRegisteredKeys = emptySet()
            nonInheritedRegisteredDefaults = emptyMap()
            return
        }
        val allDefs = LinkedHashMap<String, String>()
        val nonInhKeys = LinkedHashSet<String>()
        val nonInhDefs = LinkedHashMap<String, String>()
        for ((regName, regMeta) in registeredProperties) {
            val initVal = regMeta["initial-value"]?.takeIf { it.isNotEmpty() }
            if (initVal != null) {
                allDefs[regName] = initVal
            }
            if (regMeta["inherits"]?.trim()?.lowercase() == "false") {
                nonInhKeys.add(regName)
                if (initVal != null) {
                    nonInhDefs[regName] = initVal
                }
            }
        }
        allRegisteredDefaults = allDefs
        nonInheritedRegisteredKeys = nonInhKeys
        nonInheritedRegisteredDefaults = nonInhDefs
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
    ): Boolean {
        registeredFontFaces.addAll(compiled.fontFaces)
        for (rp in compiled.registeredProperties) {
            rp["name"]?.let { registeredProperties[it] = rp }
        }
        for (kf in compiled.keyframes) {
            compiledKeyframes[kf.name] = kf
        }
        val importHashes = if (compiled.imports.isEmpty()) "" else compiled.imports.joinToString(",") { it.contentSha256Hex }
        val cacheKey = AlienSheetCacheKey(
            sourceSha256Hex = compiled.sourceSha256Hex,
            importHashes = importHashes,
            scopeId = scopeId,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
            prefersDark = prefersDarkColorScheme
        )
        val cachedProjection = alienSheetProjectionCache[cacheKey]
        val projection = if (cachedProjection != null) {
            alienSheetProjectionCacheHits++
            cachedProjection
        } else {
            alienSheetProjectionCacheMisses++
            val activeRulePairs = ArrayList<Pair<WebCompiledRule, WebCompiledSelector>>()
            val alienRules = ArrayList<CompiledStyleRule>()
            var sourceIdx = 0
            var hasHasSelector = false
            var hasContainerQuery = false
            for (rule in compiled.rules) {
                if (rule.mediaQuery != null && !WebCssMediaL4Evaluator.matches(rule.mediaQuery.rawHeader, viewportWidth, viewportHeight, prefersDark = prefersDarkColorScheme)) {
                    continue
                }
                if (rule.containerQuery != null) {
                    hasContainerQuery = true
                }
                val hasStaticStyle = !rule.staticStyle.isEmpty()
                for (sel in rule.selectors) {
                    activeRulePairs.add(rule to sel)
                    if (!hasHasSelector && sel.compounds.any { it.hasSelectorGroups.isNotEmpty() }) {
                        hasHasSelector = true
                    }
                    if (hasStaticStyle &&
                        sel.compounds.any { (it.pseudoMask and INTERACTIVE_PSEUDO_MASK) != 0L }
                    ) {
                        val alienSelector = if (scopeId != null) {
                            rewriteSelectorForAlienScope(sel.rawSelectorText, scopeId)
                        } else {
                            sel.rawSelectorText
                        }
                        alienRules.add(
                            CompiledStyleRule(
                                selector = alienSelector,
                                style = rule.staticStyle,
                                specificity = sel.specificityPacked,
                                sourceOrder = sourceIdx++
                            )
                        )
                    }
                }
            }
            val keyframeStops = LinkedHashMap<String, List<KeyframeStop>>()
            val kfMap = LinkedHashMap<String, Map<String, Map<String, String>>>()
            for (kf in compiled.keyframes) {
                keyframeStops[kf.name] = kf.stops.map { stop ->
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
                rawCss = ""
            )
            AlienSheetProjection(
                activeRulePairs = activeRulePairs,
                alienRules = alienRules,
                keyframeStops = keyframeStops,
                cssSheet = cssSheet,
                hasHasSelector = hasHasSelector,
                hasContainerQuery = hasContainerQuery
            ).also { created ->
                if (alienSheetProjectionCache.size >= 512) {
                    alienSheetProjectionCache.entries.firstOrNull()?.let { alienSheetProjectionCache.remove(it.key) }
                }
                alienSheetProjectionCache[cacheKey] = created
            }
        }

        if (projection.hasContainerQuery) {
            anyContainerQuery = true
        }
        if (projection.keyframeStops.isNotEmpty()) {
            keyframesRegistry.putAll(projection.keyframeStops)
        }
        for ((rule, sel) in projection.activeRulePairs) {
            collectedActive.add(
                ActiveRuleEntry(
                    compiledRule = rule,
                    selector = sel,
                    isAuthor = true,
                    activeIndex = collectedActive.size
                )
            )
        }
        compiledSheetsOut.add(
            object : PrecompiledStyleSheet {
                override val name: String = sheetName
                override val styleSheet: CssStyleSheet = projection.cssSheet
                override val rawCss: String = rawCss
                override val cssResourcePath: String = resourcePath
                override val compiledRules: List<CompiledStyleRule> = projection.alienRules
            }
        )
        return projection.hasHasSelector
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
        class MutableBuckets {
            val ids = LinkedHashMap<String, MutableList<Int>>()
            val classes = LinkedHashMap<String, MutableList<Int>>()
            val tags = LinkedHashMap<String, MutableList<Int>>()
            val attrs = LinkedHashMap<String, MutableList<Int>>()
            val universal = ArrayList<Int>()

            private fun pickBestConcreteGroupTargets(
                compound: WebCompiledCompound,
                visitedDepth: Int,
                outTargets: MutableList<Pair<Byte, String>>
            ): Boolean {
                if (visitedDepth > 4) return false
                val totalGroups = compound.whereSelectorGroups.size + compound.isSelectorGroups.size
                if (totalGroups == 0) return false
                val candidateGroups = ArrayList<List<WebCompiledSelector>>(totalGroups)
                candidateGroups.addAll(compound.whereSelectorGroups)
                candidateGroups.addAll(compound.isSelectorGroups)
                candidateGroups.sortBy { it.size }
                for (group in candidateGroups) {
                    if (collectGroupTargets(group, visitedDepth, outTargets)) {
                        return true
                    }
                }
                return false
            }

            private fun collectGroupTargets(
                selectors: List<WebCompiledSelector>,
                visitedDepth: Int,
                outTargets: MutableList<Pair<Byte, String>>
            ): Boolean {
                if (selectors.isEmpty() || visitedDepth > 4) return false
                val groupTargets = ArrayList<Pair<Byte, String>>(selectors.size)
                for (subSel in selectors) {
                    if (!collectConcreteSelectorTargets(subSel, visitedDepth, groupTargets)) {
                        return false
                    }
                }
                outTargets.addAll(groupTargets)
                return true
            }

            private fun collectConcreteSelectorTargets(
                sel: WebCompiledSelector,
                visitedDepth: Int,
                outTargets: MutableList<Pair<Byte, String>>
            ): Boolean {
                if (visitedDepth > 4) return false
                val lastCompound = sel.compounds.lastOrNull() ?: return false
                if ((lastCompound.pseudoMask and WebCompiledCompound.PSEUDO_HOST) != 0L) return false
                return when (sel.bucketKind) {
                    WebCompiledSelector.BUCKET_ID -> {
                        val key = sel.bucketKey
                        if (!key.isNullOrEmpty()) {
                            outTargets.add(WebCompiledSelector.BUCKET_ID to key)
                            true
                        } else {
                            false
                        }
                    }
                    WebCompiledSelector.BUCKET_CLASS -> {
                        val key = sel.bucketKey
                        if (!key.isNullOrEmpty()) {
                            outTargets.add(WebCompiledSelector.BUCKET_CLASS to key)
                            true
                        } else {
                            false
                        }
                    }
                    WebCompiledSelector.BUCKET_TAG -> {
                        val key = sel.bucketKey
                        if (!key.isNullOrEmpty()) {
                            outTargets.add(WebCompiledSelector.BUCKET_TAG to key)
                            true
                        } else {
                            false
                        }
                    }
                    else -> {
                        val firstAttrName = lastCompound.attributes.firstOrNull()?.name
                        if (!firstAttrName.isNullOrEmpty()) {
                            outTargets.add(BUCKET_ATTR to firstAttrName)
                            true
                        } else {
                            pickBestConcreteGroupTargets(lastCompound, visitedDepth + 1, outTargets)
                        }
                    }
                }
            }

            fun add(index: Int, sel: WebCompiledSelector) {
                when (sel.bucketKind) {
                    WebCompiledSelector.BUCKET_ID -> {
                        val key = sel.bucketKey
                        if (!key.isNullOrEmpty()) ids.getOrPut(key) { ArrayList() }.add(index)
                        else universal.add(index)
                    }
                    WebCompiledSelector.BUCKET_CLASS -> {
                        val key = sel.bucketKey
                        if (!key.isNullOrEmpty()) classes.getOrPut(key) { ArrayList() }.add(index)
                        else universal.add(index)
                    }
                    WebCompiledSelector.BUCKET_TAG -> {
                        val key = sel.bucketKey
                        if (!key.isNullOrEmpty()) tags.getOrPut(key) { ArrayList() }.add(index)
                        else universal.add(index)
                    }
                    else -> {
                        val lastCompound = sel.compounds.lastOrNull()
                        if (lastCompound != null &&
                            (lastCompound.pseudoMask and WebCompiledCompound.PSEUDO_HOST) == 0L
                        ) {
                            val firstAttrName = lastCompound.attributes.firstOrNull()?.name
                            if (!firstAttrName.isNullOrEmpty()) {
                                attrs.getOrPut(firstAttrName) { ArrayList() }.add(index)
                                return
                            }
                            if (lastCompound.whereSelectorGroups.isNotEmpty() || lastCompound.isSelectorGroups.isNotEmpty()) {
                                val targets = ArrayList<Pair<Byte, String>>()
                                if (pickBestConcreteGroupTargets(lastCompound, 0, targets) && targets.isNotEmpty()) {
                                    for ((kind, key) in LinkedHashSet(targets)) {
                                        when (kind) {
                                            WebCompiledSelector.BUCKET_ID -> ids.getOrPut(key) { ArrayList() }.add(index)
                                            WebCompiledSelector.BUCKET_CLASS -> classes.getOrPut(key) { ArrayList() }.add(index)
                                            WebCompiledSelector.BUCKET_TAG -> tags.getOrPut(key) { ArrayList() }.add(index)
                                            BUCKET_ATTR -> attrs.getOrPut(key) { ArrayList() }.add(index)
                                        }
                                    }
                                    return
                                }
                            }
                        }
                        universal.add(index)
                    }
                }
            }

            fun freeze(): RuleBuckets = RuleBuckets(
                idBuckets = ids.mapValues { (_, list) -> list.toIntArray() },
                classBuckets = classes.mapValues { (_, list) -> list.toIntArray() },
                tagBuckets = tags.mapValues { (_, list) -> list.toIntArray() },
                attrBuckets = attrs.mapValues { (_, list) -> list.toIntArray() },
                universalBucket = universal.toIntArray()
            )
        }

        val normal = MutableBuckets()
        val pseudo = MutableBuckets()
        for ((index, entry) in rules.withIndex()) {
            val sel = entry.selector
            if (sel.pseudoElement != null) {
                pseudo.add(index, sel)
            } else {
                normal.add(index, sel)
            }
        }
        normalBuckets = normal.freeze()
        pseudoBuckets = pseudo.freeze()
    }

    internal fun normalBucketsForTest(): RuleBuckets = normalBuckets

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
    ): WebResolvedElementStyle = resolveElementStyleInternal(
        element = element,
        viewportWidth = viewportWidth,
        viewportHeight = viewportHeight,
        pseudoElement = pseudoElement,
        skipIfNoPseudoMatch = false
    )!!

    fun resolvePseudoElementStyleIfMatched(
        element: WebDomElement,
        viewportWidth: Int,
        viewportHeight: Int,
        pseudoElement: String
    ): WebResolvedElementStyle? = resolveElementStyleInternal(
        element = element,
        viewportWidth = viewportWidth,
        viewportHeight = viewportHeight,
        pseudoElement = pseudoElement,
        skipIfNoPseudoMatch = true
    )

    private fun resolveElementStyleInternal(
        element: WebDomElement,
        viewportWidth: Int,
        viewportHeight: Int,
        pseudoElement: String?,
        skipIfNoPseudoMatch: Boolean
    ): WebResolvedElementStyle? {
        val normalizedPseudo = pseudoElement
            ?.trim()
            ?.removePrefix("::")
            ?.removePrefix(":")
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() }

        if (normalizedPseudo == null && element.animatedStyleOverrides.isEmpty()) {
            val cached = element.cachedResolvedElementStyle
            if (cached != null &&
                element.cachedResolvedSheetEpoch == sheetEpoch &&
                element.cachedResolvedElementInlineRev == element.inlineStyleRevision &&
                element.cachedResolvedViewportW == viewportWidth &&
                element.cachedResolvedViewportH == viewportHeight
            ) {
                return cached
            }
        } else if (skipIfNoPseudoMatch && element.animatedStyleOverrides.isEmpty()) {
            if (normalizedPseudo == "before" &&
                element.cachedBeforePseudoValid &&
                element.cachedBeforePseudoSheetEpoch == sheetEpoch &&
                element.cachedBeforePseudoInlineRev == element.inlineStyleRevision &&
                element.cachedBeforePseudoViewportW == viewportWidth &&
                element.cachedBeforePseudoViewportH == viewportHeight
            ) {
                return element.cachedBeforePseudoStyle
            }
            if (normalizedPseudo == "after" &&
                element.cachedAfterPseudoValid &&
                element.cachedAfterPseudoSheetEpoch == sheetEpoch &&
                element.cachedAfterPseudoInlineRev == element.inlineStyleRevision &&
                element.cachedAfterPseudoViewportW == viewportWidth &&
                element.cachedAfterPseudoViewportH == viewportHeight
            ) {
                return element.cachedAfterPseudoStyle
            }
        }

        val rules = activeRules
        val matched = ArrayList<ActiveRuleEntry>(16)
        val seenRuleIndices = HashSet<Int>(32)
        val ownerShadowRoot = findOwningShadowRoot(element)
        val elementDoc = element.ownerDocument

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
                effectiveScopeRoot = ownerShadowRoot ?: elementDoc
            }

            if (entry.compiledRule.containerQuery != null &&
                !matchesContainerQuery(element, entry.compiledRule.containerQuery, viewportWidth, viewportHeight)
            ) {
                return
            }

            if (matchesCompiledWithExtendedPseudos(element, sel, effectiveScopeRoot)) {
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

        val targetBuckets = if (normalizedPseudo != null) pseudoBuckets else normalBuckets
        checkBucket(targetBuckets.universalBucket)
        checkBucket(targetBuckets.tagBuckets[element.lowerTagName])
        for (cls in element.classOrder) {
            checkBucket(targetBuckets.classBuckets[cls])
        }
        val elId = element.id
        if (elId.isNotEmpty()) {
            checkBucket(targetBuckets.idBuckets[elId])
        }
        if (targetBuckets.attrBuckets.isNotEmpty() && element.attributesMap.isNotEmpty()) {
            val isSvgEl = element.namespaceURI == WebDomElement.SVG_NAMESPACE
            for (attrKey in element.attributesMap.keys) {
                val lookup = if (isSvgEl) attrKey.lowercase() else attrKey
                checkBucket(targetBuckets.attrBuckets[lookup])
            }
        }

        if (skipIfNoPseudoMatch && normalizedPseudo != null && matched.isEmpty()) {
            if (element.animatedStyleOverrides.isEmpty()) {
                when (normalizedPseudo) {
                    "before" -> {
                        element.cachedBeforePseudoStyle = null
                        element.cachedBeforePseudoSheetEpoch = sheetEpoch
                        element.cachedBeforePseudoViewportW = viewportWidth
                        element.cachedBeforePseudoViewportH = viewportHeight
                        element.cachedBeforePseudoInlineRev = element.inlineStyleRevision
                        element.cachedBeforePseudoValid = true
                    }
                    "after" -> {
                        element.cachedAfterPseudoStyle = null
                        element.cachedAfterPseudoSheetEpoch = sheetEpoch
                        element.cachedAfterPseudoViewportW = viewportWidth
                        element.cachedAfterPseudoViewportH = viewportHeight
                        element.cachedAfterPseudoInlineRev = element.inlineStyleRevision
                        element.cachedAfterPseudoValid = true
                    }
                }
            }
            return null
        }

        val parentResolved = if (normalizedPseudo != null) {
            resolveElementStyle(element, viewportWidth, viewportHeight, null)
        } else {
            (element.parentNode as? WebDomElement)?.let { parentEl ->
                resolveElementStyle(parentEl, viewportWidth, viewportHeight, null)
            }
        }

        // Cascade order: UA (false) -> Author (true), then @layer order (layered < unlayered), then specificity, originOrder, activeIndex
        matched.sortWith { a, b ->
            if (a.isAuthor != b.isAuthor) {
                return@sortWith if (!a.isAuthor) -1 else 1
            }
            if (a.compiledRule.layerOrder != b.compiledRule.layerOrder) {
                return@sortWith a.compiledRule.layerOrder.compareTo(b.compiledRule.layerOrder)
            }
            val specCmp = a.selector.compareTo(b.selector)
            if (specCmp != 0) return@sortWith specCmp
            if (a.compiledRule.originOrder != b.compiledRule.originOrder) {
                return@sortWith a.compiledRule.originOrder.compareTo(b.compiledRule.originOrder)
            }
            a.activeIndex.compareTo(b.activeIndex)
        }

        // 1. Custom properties: zero-copy inheritance when unchanged; resolve var(--*) only for mutated keys
        val (inlineStatic, inlineDeferred, inlineCustom, inlineExtra, inlineExtraImp) = if (pseudoElement == null) {
            obtainCompiledInlineDeclarations(element)
        } else {
            InlineCompiledParts.EMPTY
        }
        var hasRuleCustomProps = false
        for (entry in matched) {
            if (entry.compiledRule.customProperties.isNotEmpty()) {
                hasRuleCustomProps = true
                break
            }
        }
        val canShareParentVars = parentResolved != null &&
            !hasRuleCustomProps &&
            inlineCustom.isEmpty() &&
            (nonInheritedRegisteredKeys.isEmpty() ||
                nonInheritedRegisteredKeys.none { k ->
                    val cur = parentResolved.resolvedCustomProperties[k]
                    val def = nonInheritedRegisteredDefaults[k]
                    cur != def
                })

        val resolvedVars: Map<String, String> = if (canShareParentVars) {
            parentResolved!!.resolvedCustomProperties
        } else {
            val parentVars = parentResolved?.resolvedCustomProperties
            val mutableVars = LinkedHashMap<String, String>((parentVars?.size ?: 0) + 16)
            val changedKeys = LinkedHashSet<String>()
            if (parentVars != null) {
                mutableVars.putAll(parentVars)
                if (nonInheritedRegisteredKeys.isNotEmpty()) {
                    for (nk in nonInheritedRegisteredKeys) {
                        val defVal = nonInheritedRegisteredDefaults[nk]
                        if (defVal != null) {
                            mutableVars[nk] = defVal
                            if ('(' in defVal) changedKeys.add(nk)
                        } else {
                            mutableVars.remove(nk)
                        }
                    }
                }
            } else if (allRegisteredDefaults.isNotEmpty()) {
                mutableVars.putAll(allRegisteredDefaults)
                for ((rk, rv) in allRegisteredDefaults) {
                    if ('(' in rv) changedKeys.add(rk)
                }
            }
            for (entry in matched) {
                val cp = entry.compiledRule.customProperties
                if (cp.isNotEmpty()) {
                    mutableVars.putAll(cp)
                    changedKeys.addAll(cp.keys)
                }
            }
            if (inlineCustom.isNotEmpty()) {
                mutableVars.putAll(inlineCustom)
                changedKeys.addAll(inlineCustom.keys)
            }
            if (changedKeys.isNotEmpty()) {
                for (k in changedKeys) {
                    val raw = mutableVars[k] ?: continue
                    if (raw.contains("var(", ignoreCase = true)) {
                        mutableVars[k] = WebCssStylesheetCompiler.resolveVarTokens(
                            WebCssStylesheetCompiler.tokenizeVarExpression(raw),
                            mutableVars
                        )
                    }
                }
            }
            mutableVars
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
        if (parentResolved != null && parentResolved.resolvedExtraProperties.isNotEmpty()) {
            for ((ek, ev) in parentResolved.resolvedExtraProperties) {
                if (ek in INHERITED_PROPERTIES) extraProps[ek] = ev
            }
        }
        if (!extraProps.containsKey("color-scheme") && element.lowerTagName == "html") {
            readDocumentMetaColorScheme(element.ownerDocument)?.let { metaScheme ->
                extraProps["color-scheme"] = metaScheme
            }
        }
        val elementDarkSchemeActive = computePrePassDarkColorScheme(
            inheritedScheme = extraProps["color-scheme"],
            matched = matched,
            inlineExtra = inlineExtra,
            inlineDeferred = inlineDeferred,
            resolvedVars = resolvedVars
        )

        val rootEl = element.ownerDocument?.documentElement
        val rootFontSize = if (rootEl != null) {
            if (rootEl !== element && (rootEl.cachedResolvedElementStyle == null || rootEl.cachedResolvedSheetEpoch != sheetEpoch)) {
                resolveElementStyle(rootEl, viewportWidth, viewportHeight, null)
            }
            rootEl.resolvedFontSizePx ?: 16f
        } else {
            16f
        }
        val parentFontSize = parentResolved?.fontSizePx ?: 16f
        val parentEl = element.parentNode as? WebDomElement

        var preResolvedColor = parentMerged?.color
        var preResolvedColorImportant = false
        for (entry in matched) {
            val st = entry.compiledRule.staticStyle
            if (st.hasProperty(CssProperty.COLOR)) {
                val imp = st.isImportant(CssProperty.COLOR)
                if (imp || !preResolvedColorImportant) {
                    preResolvedColor = st.color
                    if (imp) preResolvedColorImportant = true
                }
            }
            for (decl in entry.compiledRule.deferredDecls) {
                if (decl.propertyName == "color" && (decl.important || !preResolvedColorImportant)) {
                    val s = if (decl.tokens.isNotEmpty()) WebCssStylesheetCompiler.resolveVarTokens(decl.tokens, resolvedVars) else decl.rawValue
                    val cur = if (s.contains("currentcolor", ignoreCase = true)) {
                        s.replace(CURRENT_COLOR_REGEX, parentMerged?.color?.toCssRgbaString() ?: "rgb(0, 0, 0)")
                    } else {
                        s
                    }
                    val ld = resolveLightDarkAndSystemColors(cur, elementDarkSchemeActive)
                    WebCssStylesheetCompiler.parseCssColor(ld)?.let {
                        preResolvedColor = it
                        if (decl.important) preResolvedColorImportant = true
                    }
                }
            }
        }
        if (normalizedPseudo == null) {
            if (inlineStatic.hasProperty(CssProperty.COLOR)) {
                val imp = inlineStatic.isImportant(CssProperty.COLOR)
                if (imp || !preResolvedColorImportant) {
                    preResolvedColor = inlineStatic.color
                    if (imp) preResolvedColorImportant = true
                }
            }
            for (decl in inlineDeferred) {
                if (decl.propertyName == "color" && (decl.important || !preResolvedColorImportant)) {
                    val s = if (decl.tokens.isNotEmpty()) WebCssStylesheetCompiler.resolveVarTokens(decl.tokens, resolvedVars) else decl.rawValue
                    val cur = if (s.contains("currentcolor", ignoreCase = true)) {
                        s.replace(CURRENT_COLOR_REGEX, parentMerged?.color?.toCssRgbaString() ?: "rgb(0, 0, 0)")
                    } else {
                        s
                    }
                    val ld = resolveLightDarkAndSystemColors(cur, elementDarkSchemeActive)
                    WebCssStylesheetCompiler.parseCssColor(ld)?.let {
                        preResolvedColor = it
                        if (decl.important) preResolvedColorImportant = true
                    }
                }
            }
        }

        fun applyInitialToTarget(targetStyle: ComponentStyle, prop: CssProperty?, propName: String, important: Boolean) {
            fun set(block: ComponentStyle.() -> Unit) {
                if (important) targetStyle.important(block) else targetStyle.update(block)
            }
            when (prop) {
                CssProperty.VISIBILITY -> set { visibility = CssVisibility.VISIBLE }
                CssProperty.OPACITY -> set { opacity = 1f }
                CssProperty.BACKGROUND_COLOR -> set { backgroundColor = RgbaColor.TRANSPARENT }
                CssProperty.BACKGROUND -> set {
                    backgroundColor = RgbaColor.TRANSPARENT
                    backgroundImage = CssBackgroundImage.NONE
                }
                CssProperty.BORDER -> set {
                    borderWidth = CssEdgeLengths.ZERO
                    borderTopWidth = CssLength.ZERO
                    borderRightWidth = CssLength.ZERO
                    borderBottomWidth = CssLength.ZERO
                    borderLeftWidth = CssLength.ZERO
                    borderStyle = CssBorderStyle.NONE
                    borderTopStyle = CssBorderStyle.NONE
                    borderRightStyle = CssBorderStyle.NONE
                    borderBottomStyle = CssBorderStyle.NONE
                    borderLeftStyle = CssBorderStyle.NONE
                    borderColor = null
                    borderTopColor = null
                    borderRightColor = null
                    borderBottomColor = null
                    borderLeftColor = null
                }
                CssProperty.BORDER_STYLE -> set {
                    borderStyle = CssBorderStyle.NONE
                    borderTopStyle = CssBorderStyle.NONE
                    borderRightStyle = CssBorderStyle.NONE
                    borderBottomStyle = CssBorderStyle.NONE
                    borderLeftStyle = CssBorderStyle.NONE
                }
                CssProperty.BORDER_TOP_STYLE -> set { borderTopStyle = CssBorderStyle.NONE }
                CssProperty.BORDER_RIGHT_STYLE -> set { borderRightStyle = CssBorderStyle.NONE }
                CssProperty.BORDER_BOTTOM_STYLE -> set { borderBottomStyle = CssBorderStyle.NONE }
                CssProperty.BORDER_LEFT_STYLE -> set { borderLeftStyle = CssBorderStyle.NONE }
                CssProperty.BORDER_TOP -> set {
                    borderTopWidth = CssLength.ZERO
                    borderTopStyle = CssBorderStyle.NONE
                    borderTopColor = null
                }
                CssProperty.BORDER_RIGHT -> set {
                    borderRightWidth = CssLength.ZERO
                    borderRightStyle = CssBorderStyle.NONE
                    borderRightColor = null
                }
                CssProperty.BORDER_BOTTOM -> set {
                    borderBottomWidth = CssLength.ZERO
                    borderBottomStyle = CssBorderStyle.NONE
                    borderBottomColor = null
                }
                CssProperty.BORDER_LEFT -> set {
                    borderLeftWidth = CssLength.ZERO
                    borderLeftStyle = CssBorderStyle.NONE
                    borderLeftColor = null
                }
                CssProperty.BORDER_WIDTH -> set {
                    borderWidth = CssEdgeLengths.ZERO
                    borderTopWidth = CssLength.ZERO
                    borderRightWidth = CssLength.ZERO
                    borderBottomWidth = CssLength.ZERO
                    borderLeftWidth = CssLength.ZERO
                }
                CssProperty.BORDER_TOP_WIDTH -> set { borderTopWidth = CssLength.ZERO }
                CssProperty.BORDER_RIGHT_WIDTH -> set { borderRightWidth = CssLength.ZERO }
                CssProperty.BORDER_BOTTOM_WIDTH -> set { borderBottomWidth = CssLength.ZERO }
                CssProperty.BORDER_LEFT_WIDTH -> set { borderLeftWidth = CssLength.ZERO }
                null -> {
                    extraProps.remove(propName)
                    if (important) extraImportant.add(propName) else extraImportant.remove(propName)
                }
                else -> clearSingleTypedProperty(targetStyle, prop)
            }
            if (prop != null) {
                extraProps.remove(propName)
                if (!important) extraImportant.remove(propName)
            }
        }

        fun applyInheritToTarget(targetStyle: ComponentStyle, prop: CssProperty?, propName: String, important: Boolean) {
            fun set(block: ComponentStyle.() -> Unit) {
                if (important) targetStyle.important(block) else targetStyle.update(block)
            }
            if (parentMerged != null) {
                when (prop) {
                    CssProperty.BACKGROUND -> {
                        val hasBgCol = parentMerged.hasProperty(CssProperty.BACKGROUND_COLOR)
                        val hasBgImg = parentMerged.hasProperty(CssProperty.BACKGROUND_IMAGE)
                        if (hasBgCol || hasBgImg) {
                            set {
                                backgroundColor = if (hasBgCol) parentMerged.backgroundColor ?: RgbaColor.TRANSPARENT else RgbaColor.TRANSPARENT
                                if (hasBgImg) backgroundImage = parentMerged.backgroundImage
                            }
                            extraProps.remove(propName)
                            return
                        }
                    }
                    CssProperty.BORDER -> {
                        val hasAnyBorder = parentMerged.hasProperty(CssProperty.BORDER_WIDTH) ||
                            parentMerged.hasProperty(CssProperty.BORDER_TOP_WIDTH) ||
                            parentMerged.hasProperty(CssProperty.BORDER_STYLE) ||
                            parentMerged.hasProperty(CssProperty.BORDER_TOP_STYLE) ||
                            parentMerged.hasProperty(CssProperty.BORDER_COLOR) ||
                            parentMerged.hasProperty(CssProperty.BORDER_TOP_COLOR)
                        if (hasAnyBorder) {
                            set {
                                borderWidth = parentMerged.borderWidth
                                borderTopWidth = parentMerged.borderTopWidth
                                borderRightWidth = parentMerged.borderRightWidth
                                borderBottomWidth = parentMerged.borderBottomWidth
                                borderLeftWidth = parentMerged.borderLeftWidth
                                borderStyle = parentMerged.borderStyle
                                borderTopStyle = parentMerged.borderTopStyle
                                borderRightStyle = parentMerged.borderRightStyle
                                borderBottomStyle = parentMerged.borderBottomStyle
                                borderLeftStyle = parentMerged.borderLeftStyle
                                borderColor = parentMerged.borderColor
                                borderTopColor = parentMerged.borderTopColor
                                borderRightColor = parentMerged.borderRightColor
                                borderBottomColor = parentMerged.borderBottomColor
                                borderLeftColor = parentMerged.borderLeftColor
                            }
                            extraProps.remove(propName)
                            return
                        }
                    }
                    CssProperty.BORDER_TOP,
                    CssProperty.BORDER_RIGHT,
                    CssProperty.BORDER_BOTTOM,
                    CssProperty.BORDER_LEFT -> {
                        val wProp = when (prop) {
                            CssProperty.BORDER_TOP -> CssProperty.BORDER_TOP_WIDTH
                            CssProperty.BORDER_RIGHT -> CssProperty.BORDER_RIGHT_WIDTH
                            CssProperty.BORDER_BOTTOM -> CssProperty.BORDER_BOTTOM_WIDTH
                            else -> CssProperty.BORDER_LEFT_WIDTH
                        }
                        val sProp = when (prop) {
                            CssProperty.BORDER_TOP -> CssProperty.BORDER_TOP_STYLE
                            CssProperty.BORDER_RIGHT -> CssProperty.BORDER_RIGHT_STYLE
                            CssProperty.BORDER_BOTTOM -> CssProperty.BORDER_BOTTOM_STYLE
                            else -> CssProperty.BORDER_LEFT_STYLE
                        }
                        val cProp = when (prop) {
                            CssProperty.BORDER_TOP -> CssProperty.BORDER_TOP_COLOR
                            CssProperty.BORDER_RIGHT -> CssProperty.BORDER_RIGHT_COLOR
                            CssProperty.BORDER_BOTTOM -> CssProperty.BORDER_BOTTOM_COLOR
                            else -> CssProperty.BORDER_LEFT_COLOR
                        }
                        if (parentMerged.hasProperty(wProp) || parentMerged.hasProperty(sProp) || parentMerged.hasProperty(cProp)) {
                            copySingleTypedProperty(parentMerged, targetStyle, wProp, important)
                            copySingleTypedProperty(parentMerged, targetStyle, sProp, important)
                            copySingleTypedProperty(parentMerged, targetStyle, cProp, important)
                            extraProps.remove(propName)
                            return
                        }
                    }
                    else -> if (prop != null && parentMerged.hasProperty(prop)) {
                        copySingleTypedProperty(parentMerged, targetStyle, prop, important)
                        extraProps.remove(propName)
                        return
                    }
                }
            }
            if (parentResolved != null) {
                parentResolved.resolvedExtraProperties[propName]?.let { pv ->
                    if (prop != null) {
                        WebCssStylesheetCompiler.parseStaticDeclaration(targetStyle, extraProps, extraImportant, propName, pv, important)
                    } else {
                        extraProps[propName] = pv
                        if (important) extraImportant.add(propName)
                    }
                    return
                }
            }
            applyInitialToTarget(targetStyle, prop, propName, important)
        }

        // Helper to apply deferred declarations in exact cascade order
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
                    applyInheritToTarget(target, prop, decl.propertyName, decl.important)
                    if (isInline && target !== inlineStyle) {
                        applyInheritToTarget(inlineStyle, prop, decl.propertyName, decl.important)
                    }
                    return
                }
                "initial", "unset", "revert" -> {
                    val isInheritedProp = (prop != null && prop in INHERITED_CSS_PROPS) ||
                        decl.propertyName in INHERITED_PROPERTIES
                    if (lowerVal == "unset" && isInheritedProp) {
                        applyInheritToTarget(target, prop, decl.propertyName, decl.important)
                        if (isInline && target !== inlineStyle) {
                            applyInheritToTarget(inlineStyle, prop, decl.propertyName, decl.important)
                        }
                    } else {
                        applyInitialToTarget(target, prop, decl.propertyName, decl.important)
                        if (isInline && target !== inlineStyle) {
                            applyInitialToTarget(inlineStyle, prop, decl.propertyName, decl.important)
                        }
                    }
                    return
                }
            }
            val curColorResolved = if (lowerVal.contains("currentcolor")) {
                val curColor = if (decl.propertyName == "color") {
                    parentMerged?.color?.toCssRgbaString() ?: "rgb(0, 0, 0)"
                } else {
                    preResolvedColor?.toCssRgbaString()
                        ?: mergedStyle.color?.toCssRgbaString()
                        ?: parentMerged?.color?.toCssRgbaString()
                        ?: "rgb(0, 0, 0)"
                }
                resolvedStr.replace(CURRENT_COLOR_REGEX, curColor)
            } else {
                resolvedStr
            }
            val finalVal = resolveLightDarkAndSystemColors(curColorResolved, elementDarkSchemeActive)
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

        // Apply SVG presentation attributes between inheritance and matched UA/Author CSS rules
        // per SVG 2 §6.5 / CSS Cascading (specificity 0, overridden by any matched rule).
        if (normalizedPseudo == null && element.namespaceURI == WebDomElement.SVG_NAMESPACE && element.attributesMap.isNotEmpty()) {
            for ((rawAttrName, attrVal) in element.attributesMap) {
                val attrName = rawAttrName.lowercase()
                if (attrName in SVG_PRESENTATION_ATTRIBUTES &&
                    attrVal.isNotEmpty() &&
                    !attrVal.equals("inherit", ignoreCase = true)
                ) {
                    WebCssStylesheetCompiler.parseStaticDeclaration(
                        mergedStyle,
                        extraProps,
                        extraImportant,
                        attrName,
                        attrVal,
                        important = false
                    )
                }
            }
        }

        // Merge UA & Author rules in single-pass cascade order (static + extra + deferred per rule)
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
            for (decl in entry.compiledRule.deferredDecls) {
                applyDeferredDecl(decl, mergedStyle, isInline = false)
                if (entry.isAuthor) {
                    applyDeferredDecl(decl, authorStyle, isInline = false)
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
            for (decl in inlineDeferred) {
                applyDeferredDecl(decl, mergedStyle, isInline = true)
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
            for (decl in animDeferred) {
                applyDeferredDecl(decl, mergedStyle, isInline = true)
            }
        }

        // Merge individual corner radii from extraProps if specified (border-top-left-radius etc.)
        mergeIndividualCornerRadii(mergedStyle, extraProps)

        // UA dark color-scheme adaptation for unstyled root text & links when color-scheme opts in
        if (normalizedPseudo == null && elementDarkSchemeActive) {
            if (element.lowerTagName == "html" &&
                !authorStyle.hasProperty(CssProperty.COLOR) &&
                !inlineStyle.hasProperty(CssProperty.COLOR)
            ) {
                mergedStyle.color = RgbaColor(255, 255, 255, 255)
            } else if (element.lowerTagName == "a" &&
                !authorStyle.hasProperty(CssProperty.COLOR) &&
                !inlineStyle.hasProperty(CssProperty.COLOR)
            ) {
                mergedStyle.color = RgbaColor(138, 180, 248, 255)
            }
        }

        // CSS Cascade L5: for !important rules inside @layer, earlier layers beat later layers and unlayered !important
        if (matched.any {
                it.isAuthor && it.compiledRule.layerOrder != Int.MAX_VALUE &&
                    (it.compiledRule.extraImportantProps.isNotEmpty() ||
                        it.compiledRule.deferredDecls.any { d -> d.important } ||
                        it.compiledRule.staticStyle.importantBitmaskLowValue != 0L ||
                        it.compiledRule.staticStyle.importantBitmaskHighValue != 0L ||
                        it.compiledRule.staticStyle.importantBitmaskExtValue != 0L)
            }
        ) {
            val impSorted = matched.sortedWith { a, b ->
                if (a.isAuthor != b.isAuthor) return@sortedWith if (a.isAuthor) -1 else 1
                val la = a.compiledRule.layerOrder
                val lb = b.compiledRule.layerOrder
                if (la != lb) return@sortedWith lb.compareTo(la) // Int.MAX_VALUE (unlayered) first, layer 1 last
                val specCmp = a.selector.compareTo(b.selector)
                if (specCmp != 0) return@sortedWith specCmp
                if (a.compiledRule.originOrder != b.compiledRule.originOrder) {
                    return@sortedWith a.compiledRule.originOrder.compareTo(b.compiledRule.originOrder)
                }
                a.activeIndex.compareTo(b.activeIndex)
            }
            for (entry in impSorted) {
                val st = entry.compiledRule.staticStyle
                if (st.importantBitmaskLowValue != 0L ||
                    st.importantBitmaskHighValue != 0L ||
                    st.importantBitmaskExtValue != 0L
                ) {
                    for (prop in CssProperty.entries) {
                        if (st.isImportant(prop)) {
                            copySingleTypedProperty(st, mergedStyle, prop, important = true)
                            if (entry.isAuthor) copySingleTypedProperty(st, authorStyle, prop, important = true)
                        }
                    }
                }
                for (ek in entry.compiledRule.extraImportantProps) {
                    entry.compiledRule.extraDecls[ek]?.let { ev -> extraProps[ek] = ev }
                }
                for (decl in entry.compiledRule.deferredDecls) {
                    if (decl.important && decl.propertyName == "color") {
                        applyDeferredDecl(decl, mergedStyle, isInline = false)
                        if (entry.isAuthor) applyDeferredDecl(decl, authorStyle, isInline = false)
                    }
                }
            }
            // Refresh preResolvedColor after @layer !important resolution before resolving deferred `currentColor` rules
            if (normalizedPseudo != null ||
                (!inlineStatic.isImportant(CssProperty.COLOR) &&
                    inlineDeferred.none { it.propertyName == "color" && it.important })
            ) {
                preResolvedColor = mergedStyle.color ?: preResolvedColor
            }
            for (entry in impSorted) {
                for (decl in entry.compiledRule.deferredDecls) {
                    if (decl.important && decl.propertyName != "color") {
                        applyDeferredDecl(decl, mergedStyle, isInline = false)
                        if (entry.isAuthor) applyDeferredDecl(decl, authorStyle, isInline = false)
                    }
                }
            }
        }

        // Resolve any static `currentcolor` values in extraProps against resolved `color`
        if (extraProps.isNotEmpty()) {
            var resolvedColorCss: String? = null
            for (k in extraProps.keys.toList()) {
                val ev = extraProps[k] ?: continue
                if (k != "color" && ev.contains("currentcolor", ignoreCase = true)) {
                    val colCss = resolvedColorCss ?: (mergedStyle.color?.toCssRgbaString()
                        ?: parentMerged?.color?.toCssRgbaString()
                        ?: "rgb(0, 0, 0)").also { resolvedColorCss = it }
                    extraProps[k] = ev.replace(CURRENT_COLOR_REGEX, colCss)
                }
            }
        }

        // Resolve attr(...) and CSS Content L3 escapes/alt-text in ::before / ::after content
        if (normalizedPseudo == "before" || normalizedPseudo == "after") {
            val rawContent = extraProps["content"]
            if (rawContent != null && (rawContent.contains("attr(", ignoreCase = true) || rawContent.contains('\\'))) {
                val (parsed, expandedStr) = WebCssStylesheetCompiler.parseCssContentExpression(rawContent) { attrName ->
                    element.getAttribute(attrName).orEmpty()
                }
                extraProps["content"] = expandedStr
                if (parsed != null) {
                    mergedStyle.content = parsed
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
        if (normalizedPseudo == null) {
            element.resolvedFontSizePx = fontSizePx
        }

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
        } else if (skipIfNoPseudoMatch && element.animatedStyleOverrides.isEmpty()) {
            when (normalizedPseudo) {
                "before" -> {
                    element.cachedBeforePseudoStyle = resolved
                    element.cachedBeforePseudoSheetEpoch = sheetEpoch
                    element.cachedBeforePseudoViewportW = viewportWidth
                    element.cachedBeforePseudoViewportH = viewportHeight
                    element.cachedBeforePseudoInlineRev = element.inlineStyleRevision
                    element.cachedBeforePseudoValid = true
                }
                "after" -> {
                    element.cachedAfterPseudoStyle = resolved
                    element.cachedAfterPseudoSheetEpoch = sheetEpoch
                    element.cachedAfterPseudoViewportW = viewportWidth
                    element.cachedAfterPseudoViewportH = viewportHeight
                    element.cachedAfterPseudoInlineRev = element.inlineStyleRevision
                    element.cachedAfterPseudoValid = true
                }
            }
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
                lowerV.contains("currentcolor") ||
                v.contains("calc(", ignoreCase = true) || v.contains("min(", ignoreCase = true) ||
                v.contains("max(", ignoreCase = true) || v.contains("clamp(", ignoreCase = true) ||
                WebCssStylesheetCompiler.requiresDynamicThemeEvaluation(v)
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
        val rootEl = element.ownerDocument?.documentElement
        val rootFontSize = if (rootEl != null) {
            if (rootEl !== element && (rootEl.cachedResolvedElementStyle == null || rootEl.cachedResolvedSheetEpoch != sheetEpoch)) {
                resolveElementStyle(rootEl, viewportWidth, viewportHeight, null)
            }
            rootEl.resolvedFontSizePx ?: 16f
        } else {
            16f
        }
        val fontSizePx = resolved.fontSizePx
        val parentEl = element.parentNode as? WebDomElement
        val parentWidthBasis = parentEl?.cachedLayoutWidth?.takeIf { it > 0.0 }?.toFloat()
            ?: parentEl?.cachedResolvedElementStyle?.mergedStyle?.width?.resolvePx(
                CssResolveContext(
                    parentFontSizePx = fontSizePx,
                    rootFontSizePx = rootFontSize,
                    referenceBasisPx = viewportWidth.toFloat(),
                    viewportWidthPx = viewportWidth.toFloat(),
                    viewportHeightPx = viewportHeight.toFloat()
                )
            )
            ?: viewportWidth.toFloat()
        val parentHeightBasis = parentEl?.cachedLayoutHeight?.takeIf { it > 0.0 }?.toFloat()
            ?: parentEl?.cachedResolvedElementStyle?.mergedStyle?.height?.resolvePx(
                CssResolveContext(
                    parentFontSizePx = fontSizePx,
                    rootFontSizePx = rootFontSize,
                    referenceBasisPx = viewportHeight.toFloat(),
                    viewportWidthPx = viewportWidth.toFloat(),
                    viewportHeightPx = viewportHeight.toFloat()
                )
            )
            ?: viewportHeight.toFloat()

        // Format typed ComponentStyle properties into standard CSS strings lazily
        formatTypedComponentStyleToMap(st, result, fontSizePx, rootFontSize, viewportWidth, viewportHeight, parentWidthBasis, parentHeightBasis)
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
            parentWidthBasis = parentWidthBasis,
            parentHeightBasis = parentHeightBasis,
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
        viewportH: Int,
        parentWidthBasis: Float = viewportW.toFloat(),
        parentHeightBasis: Float = viewportH.toFloat()
    ) {
        val ctx = CssResolveContext(
            parentFontSizePx = fontSizePx,
            rootFontSizePx = rootFontSize,
            referenceBasisPx = parentWidthBasis,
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
            fun formatLayer(layer: com.nexustools.genericui.style.css.CssBackgroundImage): String = when {
                layer.isNone -> "none"
                layer.gradient != null -> layer.gradient!!.toCssString()
                !layer.urlOrPath.isNullOrBlank() -> "url(\"${layer.urlOrPath}\")"
                else -> "none"
            }
            out["background-image"] = if (it.layers.isNotEmpty()) {
                it.layers.joinToString(", ") { layer -> formatLayer(layer) }
            } else {
                formatLayer(it)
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
            out["line-height"] = formatLineHeightComputed(lh, ctx, fontSizePx)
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
        lenStr(st.height, parentHeightBasis)?.let { out["height"] = it }
        lenStr(st.minWidth)?.let { out["min-width"] = it }
        lenStr(st.minHeight, parentHeightBasis)?.let { out["min-height"] = it }
        lenStr(st.maxWidth)?.let { out["max-width"] = it }
        lenStr(st.maxHeight, parentHeightBasis)?.let { out["max-height"] = it }
        lenStr(st.top, parentHeightBasis)?.let { out["top"] = it }
        lenStr(st.right)?.let { out["right"] = it }
        lenStr(st.bottom, parentHeightBasis)?.let { out["bottom"] = it }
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
            lowerProp == "row-gap"
        val percentBasis = if (isVertical) {
            parentElement?.cachedLayoutHeight?.takeIf { it > 0.0 }?.toFloat()
                ?: parentElement?.cachedResolvedElementStyle?.mergedStyle?.height?.resolvePx(
                    CssResolveContext(
                        parentFontSizePx = fontSizePx,
                        rootFontSizePx = rootFontSizePx,
                        referenceBasisPx = viewportHeight.toFloat(),
                        viewportWidthPx = viewportWidth.toFloat(),
                        viewportHeightPx = viewportHeight.toFloat()
                    )
                )
                ?: viewportHeight.toFloat()
        } else {
            parentElement?.cachedLayoutWidth?.takeIf { it > 0.0 }?.toFloat()
                ?: parentElement?.cachedResolvedElementStyle?.mergedStyle?.width?.resolvePx(
                    CssResolveContext(
                        parentFontSizePx = fontSizePx,
                        rootFontSizePx = rootFontSizePx,
                        referenceBasisPx = viewportWidth.toFloat(),
                        viewportWidthPx = viewportWidth.toFloat(),
                        viewportHeightPx = viewportHeight.toFloat()
                    )
                )
                ?: viewportWidth.toFloat()
        }
        val isUnitlessNumberProp = lowerProp == "opacity" ||
            lowerProp == "z-index" ||
            lowerProp == "flex-grow" ||
            lowerProp == "flex-shrink" ||
            lowerProp == "order" ||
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
            val isPurePercentExpr = lowerProp in PERCENT_LENGTH_PROPS &&
                tl.contains('%') &&
                !CSS_NON_PERCENT_LENGTH_UNIT_REGEX.containsMatchIn(tl)
            val evaluated = WebCssMathEvaluator.evaluateLengthPx(
                rawValue = tok,
                fontSizePx = fontSizePx,
                rootFontSizePx = rootFontSizePx,
                percentBasePx = if (isPurePercentExpr) 100f else percentBasis,
                viewportWidthPx = viewportWidth.toFloat(),
                viewportHeightPx = viewportHeight.toFloat()
            ) ?: return tok
            if (isPurePercentExpr) {
                val rounded = (evaluated * 10000f).roundToInt() / 10000f
                val str = if (rounded == rounded.toInt().toFloat()) {
                    rounded.toInt().toString()
                } else {
                    rounded.toString().trimEnd('0').trimEnd('.')
                }
                return "$str%"
            }
            val emitUnitless = isUnitlessNumberProp ||
                (lowerProp == "line-height" && !CSS_LENGTH_OR_PERCENT_UNIT_REGEX.containsMatchIn(tl))
            return if (emitUnitless) {
                val rounded = (evaluated * 1000f).roundToInt() / 1000f
                if (rounded == rounded.toInt().toFloat()) rounded.toInt().toString() else rounded.toString()
            } else {
                formatPx(evaluated)
            }
        }

        fun evaluateEmbeddedMathFunctions(input: String): String {
            val sb = StringBuilder(input.length)
            var i = 0
            val len = input.length
            while (i < len) {
                val atIdentBoundary = i == 0 ||
                    (!input[i - 1].isLetterOrDigit() && input[i - 1] != '-' && input[i - 1] != '_')
                var fnLen = 0
                if (atIdentBoundary) {
                    fnLen = when {
                        input.regionMatches(i, "calc(", 0, 5, ignoreCase = true) -> 4
                        input.regionMatches(i, "min(", 0, 4, ignoreCase = true) -> 3
                        input.regionMatches(i, "max(", 0, 4, ignoreCase = true) -> 3
                        input.regionMatches(i, "clamp(", 0, 6, ignoreCase = true) -> 5
                        else -> 0
                    }
                }
                if (fnLen > 0) {
                    val openParen = i + fnLen
                    val closeParen = findMatchingParen(input, openParen)
                    if (closeParen > openParen) {
                        val fnExpr = input.substring(i, closeParen + 1)
                        val evaluated = evalSingleToken(fnExpr)
                        if (evaluated != fnExpr) {
                            sb.append(evaluated)
                        } else {
                            sb.append(input, i, openParen + 1)
                            sb.append(evaluateEmbeddedMathFunctions(input.substring(openParen + 1, closeParen)))
                            sb.append(')')
                        }
                        i = closeParen + 1
                        continue
                    }
                }
                sb.append(input[i])
                i++
            }
            return sb.toString()
        }

        val trimmed = substituted.trim()
        if ((lowerVal.startsWith("calc(") || lowerVal.startsWith("min(") || lowerVal.startsWith("max(") || lowerVal.startsWith("clamp(")) &&
            trimmed.endsWith(")") && findMatchingParen(trimmed, trimmed.indexOf('(')) == trimmed.lastIndex
        ) {
            return evalSingleToken(trimmed)
        }
        return evaluateEmbeddedMathFunctions(trimmed)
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
        val kl = k.lowercase()
        val fromV = before.declarations[k]
        val toV = after.declarations[k]
        val isUnitless = kl == "opacity" || kl == "z-index" || kl == "flex-grow" ||
            kl == "flex-shrink" || kl == "order" || kl == "font-weight" ||
            (kl == "line-height" &&
                (fromV == null || !CSS_LENGTH_OR_PERCENT_UNIT_REGEX.containsMatchIn(fromV)) &&
                (toV == null || !CSS_LENGTH_OR_PERCENT_UNIT_REGEX.containsMatchIn(toV)))
        if (fromV != null && toV != null) {
            val fNum = fromV.toFloatOrNull()
            val tNum = toV.toFloatOrNull()
            if (isUnitless && fNum != null && tNum != null) {
                val interpolated = fNum + (tNum - fNum) * localT
                val rounded = (interpolated * 1000f).roundToInt() / 1000f
                out[k] = if (rounded == rounded.toInt().toFloat()) rounded.toInt().toString() else rounded.toString()
            } else {
                val fPx = WebCssMathEvaluator.evaluateLengthPx(fromV)
                val tPx = WebCssMathEvaluator.evaluateLengthPx(toV)
                if (!isUnitless && fPx != null && tPx != null && (fromV.endsWith("px") || toV.endsWith("px"))) {
                    out[k] = formatPx(fPx + (tPx - fPx) * localT)
                } else if (fNum != null && tNum != null) {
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
            if (!WebCssMediaL4Evaluator.matches(queryExpr, cw, ch, prefersDark = prefersDarkColorScheme)) return false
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
            CssProperty.BACKGROUND_IMAGE -> set { backgroundImage = src.backgroundImage }
            CssProperty.BORDER_WIDTH -> set { borderWidth = src.borderWidth }
            CssProperty.BORDER_TOP_WIDTH -> set { borderTopWidth = src.borderTopWidth }
            CssProperty.BORDER_RIGHT_WIDTH -> set { borderRightWidth = src.borderRightWidth }
            CssProperty.BORDER_BOTTOM_WIDTH -> set { borderBottomWidth = src.borderBottomWidth }
            CssProperty.BORDER_LEFT_WIDTH -> set { borderLeftWidth = src.borderLeftWidth }
            CssProperty.BORDER_STYLE -> set { borderStyle = src.borderStyle }
            CssProperty.BORDER_TOP_STYLE -> set { borderTopStyle = src.borderTopStyle }
            CssProperty.BORDER_RIGHT_STYLE -> set { borderRightStyle = src.borderRightStyle }
            CssProperty.BORDER_BOTTOM_STYLE -> set { borderBottomStyle = src.borderBottomStyle }
            CssProperty.BORDER_LEFT_STYLE -> set { borderLeftStyle = src.borderLeftStyle }
            CssProperty.BORDER_COLOR -> set { borderColor = src.borderColor }
            CssProperty.BORDER_TOP_COLOR -> set { borderTopColor = src.borderTopColor }
            CssProperty.BORDER_RIGHT_COLOR -> set { borderRightColor = src.borderRightColor }
            CssProperty.BORDER_BOTTOM_COLOR -> set { borderBottomColor = src.borderBottomColor }
            CssProperty.BORDER_LEFT_COLOR -> set { borderLeftColor = src.borderLeftColor }
            CssProperty.OUTLINE_WIDTH -> set { outlineWidth = src.outlineWidth }
            CssProperty.OUTLINE_STYLE -> set { outlineStyle = src.outlineStyle }
            CssProperty.OUTLINE_COLOR -> set { outlineColor = src.outlineColor }
            CssProperty.OUTLINE_OFFSET -> set { outlineOffset = src.outlineOffset }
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
                CssProperty.BACKGROUND_COLOR -> backgroundColor = RgbaColor.TRANSPARENT
                CssProperty.BACKGROUND_IMAGE -> backgroundImage = CssBackgroundImage.NONE
                CssProperty.OPACITY -> opacity = null
                CssProperty.DISPLAY -> display = null
                CssProperty.POSITION -> position = null
                CssProperty.VISIBILITY -> visibility = null
                CssProperty.WIDTH -> width = null
                CssProperty.HEIGHT -> height = null
                CssProperty.MIN_WIDTH -> minWidth = null
                CssProperty.MIN_HEIGHT -> minHeight = null
                CssProperty.MAX_WIDTH -> maxWidth = null
                CssProperty.MAX_HEIGHT -> maxHeight = null
                CssProperty.TOP -> top = null
                CssProperty.RIGHT -> right = null
                CssProperty.BOTTOM -> bottom = null
                CssProperty.LEFT -> left = null
                CssProperty.MARGIN_TOP -> marginTop = null
                CssProperty.MARGIN_RIGHT -> marginRight = null
                CssProperty.MARGIN_BOTTOM -> marginBottom = null
                CssProperty.MARGIN_LEFT -> marginLeft = null
                CssProperty.PADDING_TOP -> paddingTop = null
                CssProperty.PADDING_RIGHT -> paddingRight = null
                CssProperty.PADDING_BOTTOM -> paddingBottom = null
                CssProperty.PADDING_LEFT -> paddingLeft = null
                CssProperty.FONT_SIZE -> fontSize = null
                CssProperty.FONT_WEIGHT -> {
                    fontWeight = null
                    fontWeightNumeric = null
                }
                CssProperty.FONT_FAMILY -> fontFamily = null
                CssProperty.FONT_STYLE -> fontStyle = null
                CssProperty.LINE_HEIGHT -> lineHeight = null
                CssProperty.LETTER_SPACING -> letterSpacing = null
                CssProperty.TEXT_ALIGN -> textAlign = null
                CssProperty.TEXT_DECORATION -> textDecoration = null
                CssProperty.TEXT_TRANSFORM -> textTransform = null
                CssProperty.WHITE_SPACE -> whiteSpace = null
                CssProperty.LIST_STYLE_TYPE -> listStyleType = null
                CssProperty.BORDER_RADIUS -> borderRadius = null
                CssProperty.BOX_SHADOW -> boxShadow = null
                CssProperty.TEXT_SHADOW -> textShadow = null
                CssProperty.TRANSFORM -> transform = null
                CssProperty.FILTER -> filter = null
                CssProperty.BACKDROP_FILTER -> backdropFilter = null
                CssProperty.OUTLINE_WIDTH -> outlineWidth = null
                CssProperty.OUTLINE_STYLE -> outlineStyle = null
                CssProperty.OUTLINE_COLOR -> outlineColor = null
                CssProperty.OUTLINE_OFFSET -> outlineOffset = null
                CssProperty.Z_INDEX -> zIndex = null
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
        parentWidthBasis: Float = viewportW.toFloat(),
        parentHeightBasis: Float = viewportH.toFloat(),
        isPseudo: Boolean
    ) {
        setDefault(map, "display", "inline")
        setDefault(map, "position", "static")
        setDefault(map, "box-sizing", "content-box")
        setDefault(map, "visibility", "visible")
        setDefault(map, "opacity", "1")
        setDefault(map, "z-index", "auto")
        setDefault(map, "color", if (isElementDarkColorScheme(element, element.cachedResolvedElementStyle?.resolvedExtraProperties)) "rgb(255, 255, 255)" else "rgb(0, 0, 0)")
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

        for (unitlessProp in listOf("opacity", "z-index", "flex-grow", "flex-shrink", "order")) {
            val v = map[unitlessProp]?.trim() ?: continue
            val vl = v.lowercase()
            if (vl.startsWith("calc(") || vl.startsWith("min(") || vl.startsWith("max(") || vl.startsWith("clamp(")) {
                val evaluated = WebCssMathEvaluator.evaluateLengthPx(
                    v,
                    fontSizePx = fontSizePx,
                    rootFontSizePx = rootFontSizePx,
                    percentBasePx = if (unitlessProp == "opacity") 1f else 0f,
                    viewportWidthPx = viewportW.toFloat(),
                    viewportHeightPx = viewportH.toFloat()
                ) ?: continue
                val clamped = if (unitlessProp == "opacity") evaluated.coerceIn(0f, 1f) else evaluated
                val rounded = (clamped * 1000f).roundToInt() / 1000f
                map[unitlessProp] = if (rounded == rounded.toInt().toFloat()) rounded.toInt().toString() else rounded.toString()
            }
        }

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
                val basis = when {
                    lenProp == "top" || lenProp == "bottom" || lenProp == "row-gap" -> parentHeightBasis
                    lenProp.startsWith("margin-") || lenProp.startsWith("padding-") ||
                        lenProp == "left" || lenProp == "right" || lenProp == "gap" ||
                        lenProp == "column-gap" || lenProp == "text-indent" -> parentWidthBasis
                    else -> 0f
                }
                val px = WebCssMathEvaluator.evaluateLengthPx(v, fontSizePx, rootFontSizePx, basis, viewportW.toFloat(), viewportH.toFloat())
                if (px != null) map[lenProp] = formatPx(px)
            } else if (v == null && (lenProp.startsWith("margin-") || lenProp.startsWith("padding-") || lenProp.startsWith("border-"))) {
                map[lenProp] = "0px"
            }
        }

        if (!isPseudo && element.cachedLayoutWidth > 0.0 && (map["width"] == null || map["width"] == "auto" || map["width"]?.endsWith("%") == true || map["width"]?.startsWith("calc(") == true)) {
            map["width"] = formatPx(element.cachedLayoutWidth.toFloat())
        } else {
            map["width"]?.let { w ->
                val px = WebCssMathEvaluator.evaluateLengthPx(w, fontSizePx, rootFontSizePx, parentWidthBasis, viewportW.toFloat(), viewportH.toFloat())
                if (px != null) map["width"] = formatPx(px)
            } ?: run { map["width"] = "auto" }
        }
        if (!isPseudo && element.cachedLayoutHeight > 0.0 && (map["height"] == null || map["height"] == "auto" || map["height"]?.endsWith("%") == true || map["height"]?.startsWith("calc(") == true)) {
            map["height"] = formatPx(element.cachedLayoutHeight.toFloat())
        } else {
            map["height"]?.let { h ->
                val px = WebCssMathEvaluator.evaluateLengthPx(h, fontSizePx, rootFontSizePx, parentHeightBasis, viewportW.toFloat(), viewportH.toFloat())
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

    private fun matchesCompiledWithExtendedPseudos(
        element: WebDomElement,
        selector: WebCompiledSelector,
        scopeRoot: WebDomNode?
    ): Boolean {
        if (!selectorUsesExtendedPseudos(selector)) {
            return WebDomSelectorMatcher.matchesCompiled(element, selector, scopeRoot)
        }
        if (selector.compounds.isEmpty()) return false
        return matchCompiledAtExtended(element, selector, selector.compounds.lastIndex, scopeRoot)
    }

    private fun selectorUsesExtendedPseudos(selector: WebCompiledSelector): Boolean =
        selector.compounds.any { c ->
            (c.pseudoMask and EXTENDED_PSEUDO_MASK) != 0L ||
                c.notSelectors.any(::selectorUsesExtendedPseudos) ||
                c.isSelectorGroups.any { grp -> grp.any(::selectorUsesExtendedPseudos) } ||
                c.whereSelectorGroups.any { grp -> grp.any(::selectorUsesExtendedPseudos) } ||
                c.hasSelectorGroups.any { grp -> grp.any(::selectorUsesExtendedPseudos) } ||
                c.hostSelectors.any(::selectorUsesExtendedPseudos) ||
                c.slottedSelectors.any(::selectorUsesExtendedPseudos) ||
                c.nthMatchers.any { n -> n.filterSelectors.any(::selectorUsesExtendedPseudos) }
        }

    private fun matchCompiledAtExtended(
        element: WebDomElement,
        selector: WebCompiledSelector,
        index: Int,
        scopeRoot: WebDomNode?
    ): Boolean {
        if (!matchesCompiledCompoundExtended(element, selector.compounds[index], scopeRoot)) return false
        if (index == 0) return true
        return when (selector.combinators[index - 1]) {
            '>' -> element.parentElement?.let { matchCompiledAtExtended(it, selector, index - 1, scopeRoot) } == true
            ' ' -> {
                var p = element.parentElement
                while (p != null) {
                    if (matchCompiledAtExtended(p, selector, index - 1, scopeRoot)) return true
                    p = p.parentElement
                }
                false
            }
            '+' -> element.previousElementSibling?.let { matchCompiledAtExtended(it, selector, index - 1, scopeRoot) } == true
            '~' -> {
                var prev = element.previousElementSibling
                while (prev != null) {
                    if (matchCompiledAtExtended(prev, selector, index - 1, scopeRoot)) return true
                    prev = prev.previousElementSibling
                }
                false
            }
            else -> false
        }
    }

    private fun matchesCompiledCompoundExtended(
        element: WebDomElement,
        compound: WebCompiledCompound,
        scopeRoot: WebDomNode?
    ): Boolean {
        if ((compound.pseudoMask and EXTENDED_PSEUDO_MASK) != 0L && !matchesExtendedPseudoMask(element, compound.pseudoMask)) {
            return false
        }
        val baseCompound = compound.copy(
            pseudoMask = compound.pseudoMask and EXTENDED_PSEUDO_MASK.inv(),
            nthMatchers = emptyList(),
            notSelectors = emptyList(),
            isSelectorGroups = emptyList(),
            whereSelectorGroups = emptyList(),
            hasSelectorGroups = emptyList(),
            hostSelectors = emptyList(),
            slottedSelectors = emptyList()
        )
        val baseSelector = WebCompiledSelector(
            compounds = listOf(baseCompound),
            combinators = emptyList(),
            specificityIds = 0,
            specificityAttrs = 0,
            specificityTypes = 0,
            bucketKind = WebCompiledSelector.BUCKET_UNIVERSAL
        )
        if (!WebDomSelectorMatcher.matchesCompiled(element, baseSelector, scopeRoot)) return false
        if (compound.hostSelectors.isNotEmpty() && !compound.hostSelectors.any { matchesCompiledWithExtendedPseudos(element, it, scopeRoot) }) {
            return false
        }
        if (compound.slottedSelectors.isNotEmpty() && !compound.slottedSelectors.any { matchesCompiledWithExtendedPseudos(element, it, scopeRoot) }) {
            return false
        }
        for (nth in compound.nthMatchers) {
            if (!matchesCompiledNthExtended(element, nth, scopeRoot)) return false
        }
        for (group in compound.isSelectorGroups) {
            if (!group.any { matchesCompiledWithExtendedPseudos(element, it, scopeRoot) }) return false
        }
        for (group in compound.whereSelectorGroups) {
            if (!group.any { matchesCompiledWithExtendedPseudos(element, it, scopeRoot) }) return false
        }
        if (compound.notSelectors.isNotEmpty() && compound.notSelectors.any { matchesCompiledWithExtendedPseudos(element, it, scopeRoot) }) {
            return false
        }
        for (group in compound.hasSelectorGroups) {
            if (!matchesCompiledHasExtended(element, group)) return false
        }
        return true
    }

    private fun matchesCompiledNthExtended(
        element: WebDomElement,
        matcher: com.nexustools.genericui.ext.webview.desktop.css.WebCompiledNthMatcher,
        scopeRoot: WebDomNode?
    ): Boolean {
        val parent = element.parentNode ?: return false
        var siblings = parent.children
        if (matcher.sameType) {
            siblings = siblings.filter { it.lowerTagName == element.lowerTagName }
        } else if (matcher.filterSelectors.isNotEmpty()) {
            if (!matcher.filterSelectors.any { matchesCompiledWithExtendedPseudos(element, it, scopeRoot) }) return false
            siblings = siblings.filter { sib -> matcher.filterSelectors.any { matchesCompiledWithExtendedPseudos(sib, it, scopeRoot) } }
        }
        val rawIndex = siblings.indexOf(element)
        if (rawIndex < 0) return false
        val oneBased = if (matcher.fromEnd) siblings.size - rawIndex else rawIndex + 1
        return matcher.matchesIndex(oneBased)
    }

    private fun matchesCompiledHasExtended(element: WebDomElement, hasSelectors: List<WebCompiledSelector>): Boolean {
        for (sel in hasSelectors) {
            when (sel.leadingCombinator) {
                '>' -> if (element.children.any { matchesCompiledWithExtendedPseudos(it, sel, element) }) return true
                '+' -> if (element.nextElementSibling?.let { matchesCompiledWithExtendedPseudos(it, sel, element) } == true) return true
                '~' -> {
                    var sib = element.nextElementSibling
                    while (sib != null) {
                        if (matchesCompiledWithExtendedPseudos(sib, sel, element)) return true
                        sib = sib.nextElementSibling
                    }
                }
                else -> if (findMatchingDescendantExtended(element, sel, element)) return true
            }
        }
        return false
    }

    private fun findMatchingDescendantExtended(
        root: WebDomElement,
        selector: WebCompiledSelector,
        scopeRoot: WebDomNode
    ): Boolean {
        for (child in root.childNodes) {
            if (child is WebDomElement) {
                if (matchesCompiledWithExtendedPseudos(child, selector, scopeRoot)) return true
                if (findMatchingDescendantExtended(child, selector, scopeRoot)) return true
            }
        }
        return false
    }

    private fun matchesExtendedPseudoMask(element: WebDomElement, mask: Long): Boolean {
        if ((mask and (WebCompiledCompound.PSEUDO_IN_RANGE or WebCompiledCompound.PSEUDO_OUT_OF_RANGE)) != 0L) {
            val rangeState = evaluateRangeState(element) ?: return false
            if ((mask and WebCompiledCompound.PSEUDO_IN_RANGE) != 0L && !rangeState) return false
            if ((mask and WebCompiledCompound.PSEUDO_OUT_OF_RANGE) != 0L && rangeState) return false
        }
        if ((mask and WebCompiledCompound.PSEUDO_READ_WRITE) != 0L && !isElementReadWrite(element)) return false
        if ((mask and WebCompiledCompound.PSEUDO_READ_ONLY) != 0L && isElementReadWrite(element)) return false
        return true
    }

    /**
     * Returns `true` if [element] has a range limitation and is in range, `false` if out of range,
     * or `null` if [element] does not have a range limitation or its value is non-numeric.
     */
    private fun evaluateRangeState(element: WebDomElement): Boolean? {
        if (element.lowerTagName != "input") return null
        return when (val type = element.inputType) {
            "number", "range" -> {
                val minVal = element.getAttribute("min")?.trim()?.toDoubleOrNull()
                val maxVal = element.getAttribute("max")?.trim()?.toDoubleOrNull()
                if (type != "range" && minVal == null && maxVal == null) return null
                val raw = element.value.trim()
                if (raw.isEmpty()) return true
                val num = raw.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
                val under = minVal != null && num < minVal
                val over = maxVal != null && num > maxVal
                !(under || over)
            }
            "date", "time", "datetime-local", "month", "week" -> {
                val minStr = element.getAttribute("min")?.trim()?.takeIf { it.isNotEmpty() }
                val maxStr = element.getAttribute("max")?.trim()?.takeIf { it.isNotEmpty() }
                if (minStr == null && maxStr == null) return null
                val raw = element.value.trim()
                if (raw.isEmpty()) return true
                val under = minStr != null && raw < minStr
                val over = maxStr != null && raw > maxStr
                !(under || over)
            }
            else -> null
        }
    }

    private fun isElementReadWrite(element: WebDomElement): Boolean {
        if (isDocumentInDesignMode(element.ownerDocument)) return true
        when (element.lowerTagName) {
            "input" -> return element.inputType !in NON_EDITABLE_INPUT_TYPES &&
                !element.hasAttribute("readonly") &&
                !element.isEffectivelyDisabled()
            "textarea" -> return !element.hasAttribute("readonly") &&
                !element.isEffectivelyDisabled()
        }
        var cur: WebDomElement? = element
        while (cur != null) {
            when (cur.getAttribute("contenteditable")?.trim()?.lowercase()) {
                "", "true", "plaintext-only" -> return true
                "false" -> return false
            }
            cur = cur.parentElement
        }
        return false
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

    private fun isUnitlessCalcExpression(expr: CalcExpression): Boolean = when (expr) {
        is CalcExpression.Literal -> expr.length.calc?.let(::isUnitlessCalcExpression)
            ?: (expr.length.unit == CssUnit.NUMBER)
        is CalcExpression.BinaryOp -> isUnitlessCalcExpression(expr.left) && isUnitlessCalcExpression(expr.right)
        is CalcExpression.Func -> expr.args.isNotEmpty() && expr.args.all(::isUnitlessCalcExpression)
    }

    private fun formatLineHeightComputed(
        lh: CssLength,
        ctx: CssResolveContext,
        fontSizePx: Float
    ): String {
        if (lh.isNormal) return "normal"
        if (lh.isAuto) return "auto"
        if (lh.isNone) return "none"
        val lhCtx = ctx.copy(referenceBasisPx = fontSizePx)
        val calcExpr = lh.calc
        val px = if (calcExpr != null && isUnitlessCalcExpression(calcExpr)) {
            lh.resolvePx(lhCtx)?.let { it * fontSizePx }
        } else {
            lh.resolveLineHeightPx(lhCtx)
        }
        return if (px != null) formatPx(px) else formatCssLength(lh)
    }

    fun isDocumentDarkColorScheme(doc: WebDomDocument): Boolean {
        val bodyEl = doc.body
        val htmlEl = doc.documentElement
        val bodyScheme = bodyEl?.let { b ->
            b.cachedResolvedElementStyle?.resolvedExtraProperties?.get("color-scheme")
                ?: resolveElementStyle(b, 1024, 768).resolvedExtraProperties["color-scheme"]
        }
        val htmlScheme = htmlEl?.let { h ->
            h.cachedResolvedElementStyle?.resolvedExtraProperties?.get("color-scheme")
                ?: resolveElementStyle(h, 1024, 768).resolvedExtraProperties["color-scheme"]
        }
        val raw = bodyScheme?.takeIf { it.isNotBlank() && !it.equals("normal", ignoreCase = true) }
            ?: htmlScheme?.takeIf { it.isNotBlank() && !it.equals("normal", ignoreCase = true) }
            ?: readDocumentMetaColorScheme(doc)
        return isColorSchemeSpecDark(raw)
    }

    private fun isElementDarkColorScheme(element: WebDomElement, extraProps: Map<String, String>?): Boolean {
        val spec = extraProps?.get("color-scheme")
            ?: element.inlineStyleMap["color-scheme"]
            ?: readDocumentMetaColorScheme(element.ownerDocument)
        return isColorSchemeSpecDark(spec)
    }

    private fun computePrePassDarkColorScheme(
        inheritedScheme: String?,
        matched: List<ActiveRuleEntry>,
        inlineExtra: Map<String, String>,
        inlineDeferred: List<WebDeferredVarDecl>,
        resolvedVars: Map<String, String>
    ): Boolean {
        var effective = inheritedScheme
        var effectiveImportant = false
        for (entry in matched) {
            val imp = "color-scheme" in entry.compiledRule.extraImportantProps
            entry.compiledRule.extraDecls["color-scheme"]?.let { v ->
                if (imp || !effectiveImportant) {
                    effective = v
                    if (imp) effectiveImportant = true
                }
            }
            for (d in entry.compiledRule.deferredDecls) {
                if (d.propertyName == "color-scheme" && (d.important || !effectiveImportant)) {
                    val res = if (d.tokens.isNotEmpty()) WebCssStylesheetCompiler.resolveVarTokens(d.tokens, resolvedVars) else d.rawValue
                    if (res.isNotBlank()) {
                        effective = res
                        if (d.important) effectiveImportant = true
                    }
                }
            }
        }
        inlineExtra["color-scheme"]?.let { v ->
            val imp = v.endsWith("!important", ignoreCase = true)
            if (imp || !effectiveImportant) effective = v
        }
        for (d in inlineDeferred) {
            if (d.propertyName == "color-scheme" && (d.important || !effectiveImportant)) {
                val res = if (d.tokens.isNotEmpty()) WebCssStylesheetCompiler.resolveVarTokens(d.tokens, resolvedVars) else d.rawValue
                if (res.isNotBlank()) effective = res
            }
        }
        return isColorSchemeSpecDark(effective)
    }

    private fun isColorSchemeSpecDark(rawSpec: String?): Boolean {
        val tokens = rawSpec?.trim()?.lowercase()?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }.orEmpty()
        if (tokens.isEmpty()) return false
        if (tokens.size == 1 && tokens[0] == "normal") return false
        val hasLight = "light" in tokens
        val hasDark = "dark" in tokens
        if ("only" in tokens) {
            return hasDark && !hasLight
        }
        return when {
            hasDark && hasLight -> prefersDarkColorScheme
            hasDark -> true
            else -> false
        }
    }

    private fun readDocumentMetaColorScheme(doc: WebDomDocument?): String? {
        doc ?: return null
        fun scan(node: WebDomNode): String? {
            for (c in node.childNodes) {
                if (c is WebDomElement) {
                    if (c.lowerTagName == "meta" && c.getAttribute("name")?.trim()?.equals("color-scheme", ignoreCase = true) == true) {
                        val content = c.getAttribute("content")?.trim()
                        if (!content.isNullOrEmpty()) return content
                    }
                    if (c.lowerTagName != "body") {
                        scan(c)?.let { return it }
                    }
                }
            }
            return null
        }
        return doc.documentElement?.let(::scan)
    }

    private fun resolveLightDarkAndSystemColors(rawValue: String, isDark: Boolean): String {
        var out = rawValue
        if (out.contains("light-dark(", ignoreCase = true)) {
            out = expandLightDarkFunctions(out, isDark)
        }
        if (WebCssStylesheetCompiler.requiresDynamicThemeEvaluation(out)) {
            out = SYSTEM_COLOR_REGEX.replace(out) { m ->
                mapSystemColorToCss(m.value.lowercase(), isDark)
            }
        }
        return out
    }

    private fun expandLightDarkFunctions(input: String, isDark: Boolean): String {
        val lower = input.lowercase()
        val idx = lower.indexOf("light-dark(")
        if (idx < 0) return input
        val sb = StringBuilder(input.length)
        var cursor = 0
        while (cursor < input.length) {
            val found = input.indexOf("light-dark(", cursor, ignoreCase = true)
            if (found < 0) {
                sb.append(input, cursor, input.length)
                break
            }
            sb.append(input, cursor, found)
            val openParen = found + "light-dark".length
            val closeParen = findMatchingParen(input, openParen)
            if (closeParen < 0) {
                sb.append(input, found, input.length)
                break
            }
            val inner = input.substring(openParen + 1, closeParen)
            val commaIdx = findTopLevelComma(inner)
            if (commaIdx < 0) {
                sb.append(input, found, closeParen + 1)
            } else {
                val lightArg = inner.substring(0, commaIdx).trim()
                val darkArg = inner.substring(commaIdx + 1).trim()
                val chosen = if (isDark) darkArg else lightArg
                sb.append(expandLightDarkFunctions(chosen, isDark))
            }
            cursor = closeParen + 1
        }
        return sb.toString()
    }

    private fun findTopLevelComma(expr: String): Int {
        var depth = 0
        for (i in expr.indices) {
            when (expr[i]) {
                '(' -> depth++
                ')' -> if (depth > 0) depth--
                ',' -> if (depth == 0) return i
            }
        }
        return -1
    }

    private fun mapSystemColorToCss(keyword: String, isDark: Boolean): String = when (keyword) {
        "canvas" -> if (isDark) "rgb(18, 18, 18)" else "rgb(255, 255, 255)"
        "canvastext" -> if (isDark) "rgb(255, 255, 255)" else "rgb(0, 0, 0)"
        "field" -> if (isDark) "rgb(59, 59, 59)" else "rgb(255, 255, 255)"
        "fieldtext" -> if (isDark) "rgb(255, 255, 255)" else "rgb(0, 0, 0)"
        "buttonface" -> if (isDark) "rgb(107, 107, 107)" else "rgb(239, 239, 239)"
        "buttontext" -> if (isDark) "rgb(255, 255, 255)" else "rgb(0, 0, 0)"
        "linktext" -> if (isDark) "rgb(138, 180, 248)" else "rgb(0, 0, 238)"
        "visitedtext" -> if (isDark) "rgb(197, 138, 249)" else "rgb(85, 26, 139)"
        "activetext" -> if (isDark) "rgb(255, 102, 102)" else "rgb(255, 0, 0)"
        "highlight" -> if (isDark) "rgb(51, 144, 255)" else "rgb(0, 120, 215)"
        "highlighttext" -> "rgb(255, 255, 255)"
        "graytext" -> if (isDark) "rgb(170, 170, 170)" else "rgb(109, 109, 109)"
        "mark" -> "rgb(255, 255, 0)"
        "marktext" -> "rgb(0, 0, 0)"
        else -> keyword
    }
}
