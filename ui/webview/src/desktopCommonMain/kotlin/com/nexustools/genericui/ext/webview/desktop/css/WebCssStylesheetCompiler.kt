package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.bootstrap.TextOverflow
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.css.CssAlignContent
import com.nexustools.genericui.enums.css.CssAnimationDirection
import com.nexustools.genericui.enums.css.CssAnimationFillMode
import com.nexustools.genericui.enums.css.CssAnimationPlayState
import com.nexustools.genericui.enums.css.CssBackgroundAttachment
import com.nexustools.genericui.enums.css.CssBackgroundClip
import com.nexustools.genericui.enums.css.CssBackgroundOrigin
import com.nexustools.genericui.enums.css.CssBackgroundRepeat
import com.nexustools.genericui.enums.css.CssBorderCollapse
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssClear
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssFloat
import com.nexustools.genericui.enums.css.CssFontStyle
import com.nexustools.genericui.enums.css.CssGridAutoFlow
import com.nexustools.genericui.enums.css.CssJustifyItems
import com.nexustools.genericui.enums.css.CssJustifySelf
import com.nexustools.genericui.enums.css.CssListStyleType
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssTextDecoration
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssUserSelect
import com.nexustools.genericui.enums.css.CssVerticalAlign
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.enums.css.CssWhiteSpace
import com.nexustools.genericui.enums.css.CssWordBreak
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssEnumSchemaHash
import com.nexustools.genericui.ext.webview.desktop.engine.WebCssMathEvaluator
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssAnimationSpec
import com.nexustools.genericui.style.css.CssAspectRatio
import com.nexustools.genericui.style.css.CssAttributeMatcher
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssBackgroundPosition
import com.nexustools.genericui.style.css.CssBackgroundSize
import com.nexustools.genericui.style.css.CssContentValue
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssCustomCursor
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssFontFamily
import com.nexustools.genericui.style.css.CssGridArea
import com.nexustools.genericui.style.css.CssGridLine
import com.nexustools.genericui.style.css.CssGridPlacement
import com.nexustools.genericui.style.css.CssGridTemplateAreas
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssIterationCount
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssMediaQuery
import com.nexustools.genericui.style.css.CssProperty
import com.nexustools.genericui.style.css.CssShadowList
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransitionProperty
import com.nexustools.genericui.style.gradient.Gradient.Gradient
import com.nexustools.genericui.style.gradient.Gradient.GradientStop
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradientShape
import com.nexustools.genericui.style.transition.CssTimingFunction
import com.nexustools.genericui.style.transition.CssTransitionSpec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Compiles CSS stylesheet text, `@import` trees, `@media` blocks, `@keyframes`, Selectors L4 chains,
 * static declarations (`ComponentStyle`), and pre-tokenized `var(...)` declarations into a
 * viewport-independent [WebCompiledStyleSheet].
 */
object WebCssStylesheetCompiler {

    private const val MAX_IMPORT_DEPTH = 8

    private val IMPORT_RULE_REGEX = Regex(
        """@import\s+(?:url\(\s*(['"]?)([^'")]+)\1\s*\)|(['"])([^'"]+)\3)\s*([^;]*);""",
        RegexOption.IGNORE_CASE
    )
    private val IMPORTANT_SUFFIX_REGEX = Regex("""!\s*important\s*$""", RegexOption.IGNORE_CASE)
    private val HAS_VAR_REGEX = Regex("""\bvar\s*\(""", RegexOption.IGNORE_CASE)
    private val HAS_LIGHT_DARK_REGEX = Regex("""\blight-dark\s*\(""", RegexOption.IGNORE_CASE)
    private val HAS_MATH_REGEX = Regex("""\b(calc|min|max|clamp)\s*\(""", RegexOption.IGNORE_CASE)
    private val KEYFRAME_SPLIT_REGEX = Regex("""\s*,\s*""")

    private val DEFERRED_KEYWORDS = setOf("inherit", "initial", "unset", "revert")
    internal val SYSTEM_COLOR_KEYWORDS = setOf(
        "canvas", "canvastext", "field", "fieldtext", "buttonface", "buttontext",
        "linktext", "visitedtext", "activetext", "highlight", "highlighttext",
        "graytext", "mark", "marktext"
    )
    private val HAS_SYSTEM_COLOR_REGEX = Regex(
        """\b(canvas|canvastext|field|fieldtext|buttonface|buttontext|linktext|visitedtext|activetext|highlight|highlighttext|graytext|mark|marktext)\b""",
        RegexOption.IGNORE_CASE
    )

    internal fun requiresDynamicThemeEvaluation(cleanVal: String): Boolean {
        if (cleanVal.length < 4) return false
        val lower = cleanVal.lowercase()
        if ('(' in lower && lower.contains("light-dark") && HAS_LIGHT_DARK_REGEX.containsMatchIn(lower)) {
            return true
        }
        val maybeSystemColor = lower.contains("canvas") ||
            lower.contains("field") ||
            lower.contains("button") ||
            lower.contains("text") ||
            lower.contains("highlight") ||
            lower.contains("mark")
        return maybeSystemColor && HAS_SYSTEM_COLOR_REGEX.containsMatchIn(lower)
    }

    private val KNOWN_SUPPORTED_EXTRA_PROPS = setOf(
        "appearance", "-webkit-appearance", "object-position", "fill", "stroke",
        "stroke-width", "container-type", "container-name", "container",
        "grid-template-columns", "grid-template-rows", "grid-template-areas",
        "border-top-left-radius", "border-top-right-radius",
        "border-bottom-right-radius", "border-bottom-left-radius",
        "text-decoration", "text-decoration-line", "user-select", "-webkit-user-select",
        "aspect-ratio", "backdrop-filter", "-webkit-backdrop-filter",
        "mask", "mask-image", "-webkit-mask-image", "clip", "clip-path", "-webkit-clip-path"
    )

    private val NAMED_COLORS: Map<String, Int> = mapOf(
        "transparent" to 0x00000000,
        "black" to 0xFF000000.toInt(),
        "white" to 0xFFFFFFFF.toInt(),
        "red" to 0xFFFF0000.toInt(),
        "green" to 0xFF008000.toInt(),
        "blue" to 0xFF0000FF.toInt(),
        "yellow" to 0xFFFFFF00.toInt(),
        "cyan" to 0xFF00FFFF.toInt(),
        "aqua" to 0xFF00FFFF.toInt(),
        "magenta" to 0xFFFF00FF.toInt(),
        "fuchsia" to 0xFFFF00FF.toInt(),
        "gray" to 0xFF808080.toInt(),
        "grey" to 0xFF808080.toInt(),
        "silver" to 0xFFC0C0C0.toInt(),
        "maroon" to 0xFF800000.toInt(),
        "olive" to 0xFF808000.toInt(),
        "lime" to 0xFF00FF00.toInt(),
        "teal" to 0xFF008080.toInt(),
        "navy" to 0xFF000080.toInt(),
        "purple" to 0xFF800080.toInt(),
        "orange" to 0xFFFFA500.toInt(),
        "pink" to 0xFFFFC0CB.toInt(),
        "brown" to 0xFFA52A2A.toInt(),
        "gold" to 0xFFFFD700.toInt(),
        "coral" to 0xFFFF7F50.toInt(),
        "crimson" to 0xFFDC143C.toInt(),
        "indigo" to 0xFF4B0082.toInt(),
        "violet" to 0xFFEE82EE.toInt(),
        "tomato" to 0xFFFF6347.toInt(),
        "salmon" to 0xFFFA8072.toInt(),
        "khaki" to 0xFFF0E68C.toInt(),
        "plum" to 0xFFDDA0DD.toInt(),
        "orchid" to 0xFFDA70D6.toInt(),
        "turquoise" to 0xFF40E0D0.toInt(),
        "chocolate" to 0xFFD2691E.toInt(),
        "tan" to 0xFFD2B48C.toInt(),
        "wheat" to 0xFFF5DEB3.toInt(),
        "linen" to 0xFFFAF0E6.toInt(),
        "ivory" to 0xFFFFFFF0.toInt(),
        "beige" to 0xFFF5F5DC.toInt(),
        "azure" to 0xFFF0FFFF.toInt(),
        "lavender" to 0xFFE6E6FA.toInt(),
        "mintcream" to 0xFFF5FFFA.toInt(),
        "aliceblue" to 0xFFF0F8FF.toInt(),
        "snow" to 0xFFFFFAFA.toInt(),
        "whitesmoke" to 0xFFF5F5F5.toInt(),
        "gainsboro" to 0xFFDCDCDC.toInt(),
        "lightgray" to 0xFFD3D3D3.toInt(),
        "lightgrey" to 0xFFD3D3D3.toInt(),
        "darkgray" to 0xFFA9A9A9.toInt(),
        "darkgrey" to 0xFFA9A9A9.toInt(),
        "dimgray" to 0xFF696969.toInt(),
        "dimgrey" to 0xFF696969.toInt(),
        "slategray" to 0xFF708090.toInt(),
        "slategrey" to 0xFF708090.toInt(),
        "lightslategray" to 0xFF778899.toInt(),
        "darkslategray" to 0xFF2F4F4F.toInt(),
        "rebeccapurple" to 0xFF663399.toInt(),
        "dodgerblue" to 0xFF1E90FF.toInt(),
        "royalblue" to 0xFF4169E1.toInt(),
        "steelblue" to 0xFF4682B4.toInt(),
        "cornflowerblue" to 0xFF6495ED.toInt(),
        "skyblue" to 0xFF87CEEB.toInt(),
        "deepskyblue" to 0xFF00BFFF.toInt(),
        "lightblue" to 0xFFADD8E6.toInt(),
        "darkblue" to 0xFF00008B.toInt(),
        "midnightblue" to 0xFF191970.toInt(),
        "forestgreen" to 0xFF228B22.toInt(),
        "seagreen" to 0xFF2E8B57.toInt(),
        "limegreen" to 0xFF32CD32.toInt(),
        "lightgreen" to 0xFF90EE90.toInt(),
        "darkgreen" to 0xFF006400.toInt(),
        "darkred" to 0xFF8B0000.toInt(),
        "firebrick" to 0xFFB22222.toInt(),
        "indianred" to 0xFFCD5C5C.toInt(),
        "orangered" to 0xFFFF4500.toInt(),
        "darkorange" to 0xFFFF8C00.toInt(),
        "goldenrod" to 0xFFDAA520.toInt(),
        "hotpink" to 0xFFFF69B4.toInt(),
        "deeppink" to 0xFFFF1493.toInt()
    )

    private class CompileContext(
        val importResolver: ((rawImportSpec: String, baseUrl: String) -> Pair<WebCompiledImportRef, String>?)?,
        val originOrder: Int,
        val scopeId: String?,
        val rulesOut: MutableList<WebCompiledRule>,
        val keyframesOut: LinkedHashMap<String, WebCompiledKeyframe>,
        val importsOut: MutableList<WebCompiledImportRef>,
        val visitedImportUrls: HashSet<String>,
        val layerOrderList: MutableList<String> = ArrayList(),
        val layerRanks: LinkedHashMap<String, Int> = LinkedHashMap(),
        val fontFacesOut: MutableList<Map<String, String>> = ArrayList(),
        val registeredPropertiesOut: MutableList<Map<String, String>> = ArrayList()
    ) {
        private var anonLayerCounter: Int = 0

        fun registerLayer(rawName: String): Int {
            val clean = rawName.trim()
            if (clean.isEmpty()) return allocateAnonLayer().second
            layerRanks[clean]?.let { return it }
            val rank = layerOrderList.size + 1
            layerOrderList.add(clean)
            layerRanks[clean] = rank
            return rank
        }

        fun allocateAnonLayer(): Pair<String, Int> {
            anonLayerCounter++
            val name = "__anon_$anonLayerCounter"
            val rank = layerOrderList.size + 1
            layerOrderList.add(name)
            layerRanks[name] = rank
            return name to rank
        }
    }

    /**
     * Compiles [cssText] (plus transitive `@import`s resolved via [importResolver]) into a typed
     * [WebCompiledStyleSheet].
     */
    fun compileStyleSheet(
        cssText: String,
        baseUrl: String = "",
        sourceSha256Hex: String = WebCssEnumSchemaHash.sha256Hex(cssText.encodeToByteArray()),
        originOrder: Int = 0,
        scopeId: String? = null,
        importResolver: ((rawImportSpec: String, baseUrl: String) -> Pair<WebCompiledImportRef, String>?)? = null
    ): WebCompiledStyleSheet {
        val rules = ArrayList<WebCompiledRule>()
        val keyframes = LinkedHashMap<String, WebCompiledKeyframe>()
        val imports = ArrayList<WebCompiledImportRef>()
        val visited = HashSet<String>()
        if (baseUrl.isNotEmpty()) visited.add(baseUrl)
        val ctx = CompileContext(
            importResolver = importResolver,
            originOrder = originOrder,
            scopeId = scopeId,
            rulesOut = rules,
            keyframesOut = keyframes,
            importsOut = imports,
            visitedImportUrls = visited
        )
        compileCssFragment(cssText, baseUrl, parentMediaHeader = null, depth = 0, ctx = ctx)
        return WebCompiledStyleSheet(
            sourceUrl = baseUrl,
            sourceSha256Hex = sourceSha256Hex,
            rules = rules,
            keyframes = keyframes.values.toList(),
            imports = imports,
            layerOrder = ctx.layerOrderList.toList(),
            fontFaces = ctx.fontFacesOut.toList(),
            registeredProperties = ctx.registeredPropertiesOut.toList()
        )
    }

    private fun compileCssFragment(
        cssText: String,
        baseUrl: String,
        parentMediaHeader: String?,
        depth: Int,
        ctx: CompileContext
    ) {
        val cleanCss = cssText.trimStart('\uFEFF')
        if (cleanCss.isBlank()) return
        val stripped = stripComments(cleanCss)
        val afterImports = if (ctx.importResolver != null && depth < MAX_IMPORT_DEPTH) {
            resolveAtImports(stripped, baseUrl, parentMediaHeader, depth, ctx)
        } else {
            IMPORT_RULE_REGEX.replace(stripped, "")
        }
        parseBlocks(afterImports, parentMediaHeader, ctx)
    }

    private fun resolveAtImports(
        css: String,
        baseUrl: String,
        parentMediaHeader: String?,
        depth: Int,
        ctx: CompileContext
    ): String {
        val resolver = ctx.importResolver ?: return css
        return IMPORT_RULE_REGEX.replace(css) { match ->
            val rawUrl = (match.groupValues[2].ifEmpty { match.groupValues[4] }).trim()
            val mediaPart = match.groupValues[5].trim()
            if (rawUrl.isNotEmpty()) {
                val resolved = resolver(rawUrl, baseUrl)
                if (resolved != null) {
                    val (ref, importedCss) = resolved
                    if (ctx.visitedImportUrls.add(ref.resolvedUrl)) {
                        ctx.importsOut.add(ref)
                        val effectiveMedia = combineMediaHeaders(parentMediaHeader, mediaPart.takeIf { it.isNotEmpty() })
                        compileCssFragment(importedCss, ref.resolvedUrl, effectiveMedia, depth + 1, ctx)
                    }
                }
            }
            ""
        }
    }

    private sealed interface NestedBodyItem {
        data class Decls(val text: String) : NestedBodyItem
        data class Block(val header: String, val body: String) : NestedBodyItem
    }

    private fun emitCompiledRuleForDecls(
        declsText: String,
        compiledSelectors: List<WebCompiledSelector>,
        mediaQuery: CssMediaQuery?,
        ctx: CompileContext,
        activeLayerName: String?,
        activeLayerOrder: Int,
        activeContainerQuery: String?
    ) {
        if (declsText.isBlank() || compiledSelectors.isEmpty()) return
        val staticStyle = ComponentStyle()
        val deferredDecls = ArrayList<WebDeferredVarDecl>()
        val customProps = LinkedHashMap<String, String>()
        val extraDecls = LinkedHashMap<String, String>()
        val extraImportant = LinkedHashSet<String>()
        compileInlineDeclarations(
            declsText,
            staticStyle,
            deferredDecls,
            customProps,
            extraDecls,
            extraImportant
        )
        if (!staticStyle.isEmpty() ||
            deferredDecls.isNotEmpty() ||
            customProps.isNotEmpty() ||
            extraDecls.isNotEmpty()
        ) {
            ctx.rulesOut.add(
                WebCompiledRule(
                    selectors = compiledSelectors,
                    staticStyle = staticStyle,
                    deferredDecls = deferredDecls,
                    customProperties = customProps,
                    extraDecls = extraDecls,
                    extraImportantProps = extraImportant,
                    mediaQuery = mediaQuery,
                    originOrder = ctx.originOrder,
                    scopeId = ctx.scopeId,
                    layerName = activeLayerName,
                    layerOrder = activeLayerOrder,
                    containerQuery = activeContainerQuery
                )
            )
        }
    }

    private fun dispatchAtRuleBlock(
        header: String,
        body: String,
        mediaHeader: String?,
        parsedMediaQuery: CssMediaQuery?,
        ctx: CompileContext,
        parentSelectors: List<String>,
        activeLayerName: String?,
        activeLayerOrder: Int,
        activeContainerQuery: String?
    ) {
        val lowerHeader = header.lowercase()
        when {
            lowerHeader.startsWith("@media") -> {
                val subMedia = header.substring(6).trim()
                val combined = combineMediaHeaders(mediaHeader, subMedia)
                val combinedMq = combined?.takeIf { it.isNotBlank() }?.let { CssMediaQuery.parse(it) }
                parseBlocks(
                    css = body,
                    mediaHeader = combined,
                    parsedMediaQuery = combinedMq,
                    ctx = ctx,
                    parentSelectors = parentSelectors,
                    activeLayerName = activeLayerName,
                    activeLayerOrder = activeLayerOrder,
                    activeContainerQuery = activeContainerQuery
                )
            }
            lowerHeader.startsWith("@-webkit-keyframes") || lowerHeader.startsWith("@keyframes") -> {
                val prefixLen = if (lowerHeader.startsWith("@-webkit-keyframes")) 18 else 10
                val kfName = header.substring(prefixLen).trim().trim('"', '\'')
                if (kfName.isNotEmpty()) {
                    parseKeyframeBlock(kfName, body)?.let { ctx.keyframesOut[kfName] = it }
                }
            }
            lowerHeader.startsWith("@supports") -> {
                val cond = header.substring(9).trim()
                if (evaluateSupportsCondition(cond)) {
                    parseBlocks(
                        css = body,
                        mediaHeader = mediaHeader,
                        parsedMediaQuery = parsedMediaQuery,
                        ctx = ctx,
                        parentSelectors = parentSelectors,
                        activeLayerName = activeLayerName,
                        activeLayerOrder = activeLayerOrder,
                        activeContainerQuery = activeContainerQuery
                    )
                }
            }
            lowerHeader.startsWith("@layer") -> {
                val rawLayer = header.substring(6).trim()
                val (nextName, nextOrder) = if (rawLayer.isEmpty()) {
                    ctx.allocateAnonLayer()
                } else {
                    val fullName = if (activeLayerName != null) "$activeLayerName.$rawLayer" else rawLayer
                    fullName to ctx.registerLayer(fullName)
                }
                parseBlocks(
                    css = body,
                    mediaHeader = mediaHeader,
                    parsedMediaQuery = parsedMediaQuery,
                    ctx = ctx,
                    parentSelectors = parentSelectors,
                    activeLayerName = nextName,
                    activeLayerOrder = nextOrder,
                    activeContainerQuery = activeContainerQuery
                )
            }
            lowerHeader.startsWith("@container") -> {
                val subContainer = header.substring(10).trim()
                val combinedContainer = combineContainerQueries(activeContainerQuery, subContainer)
                parseBlocks(
                    css = body,
                    mediaHeader = mediaHeader,
                    parsedMediaQuery = parsedMediaQuery,
                    ctx = ctx,
                    parentSelectors = parentSelectors,
                    activeLayerName = activeLayerName,
                    activeLayerOrder = activeLayerOrder,
                    activeContainerQuery = combinedContainer
                )
            }
            lowerHeader == "@font-face" -> {
                val descriptors = parseDescriptorMap(body)
                if (descriptors.isNotEmpty()) {
                    ctx.fontFacesOut.add(descriptors)
                }
            }
            lowerHeader.startsWith("@property") -> {
                val propName = header.substring(9).trim()
                if (propName.startsWith("--")) {
                    val descriptors = LinkedHashMap<String, String>()
                    descriptors["name"] = propName
                    descriptors.putAll(parseDescriptorMap(body))
                    ctx.registeredPropertiesOut.add(descriptors)
                }
            }
        }
    }

    private fun parseBlocks(
        css: String,
        mediaHeader: String?,
        ctx: CompileContext,
        parentSelectors: List<String> = emptyList(),
        activeLayerName: String? = null,
        activeLayerOrder: Int = Int.MAX_VALUE,
        activeContainerQuery: String? = null,
        parsedMediaQuery: CssMediaQuery? = mediaHeader?.takeIf { it.isNotBlank() }?.let { CssMediaQuery.parse(it) }
    ) {
        val mediaQuery = parsedMediaQuery
        if (parentSelectors.isNotEmpty()) {
            val compiledParents = if (parentSelectors.size == 1) {
                compileSelectorList(parentSelectors[0])
            } else {
                parentSelectors.flatMap { compileSelectorList(it) }
            }
            if ('{' !in css) {
                emitCompiledRuleForDecls(
                    declsText = css,
                    compiledSelectors = compiledParents,
                    mediaQuery = mediaQuery,
                    ctx = ctx,
                    activeLayerName = activeLayerName,
                    activeLayerOrder = activeLayerOrder,
                    activeContainerQuery = activeContainerQuery
                )
                return
            }
            val items = splitNestedBodyItems(css)
            for (item in items) {
                when (item) {
                    is NestedBodyItem.Decls -> emitCompiledRuleForDecls(
                        declsText = item.text,
                        compiledSelectors = compiledParents,
                        mediaQuery = mediaQuery,
                        ctx = ctx,
                        activeLayerName = activeLayerName,
                        activeLayerOrder = activeLayerOrder,
                        activeContainerQuery = activeContainerQuery
                    )
                    is NestedBodyItem.Block -> {
                        if (item.header.startsWith("@")) {
                            dispatchAtRuleBlock(
                                header = item.header,
                                body = item.body,
                                mediaHeader = mediaHeader,
                                parsedMediaQuery = mediaQuery,
                                ctx = ctx,
                                parentSelectors = parentSelectors,
                                activeLayerName = activeLayerName,
                                activeLayerOrder = activeLayerOrder,
                                activeContainerQuery = activeContainerQuery
                            )
                        } else {
                            val expandedSelectors = expandNestedSelectorHeaders(parentSelectors, item.header)
                            if (expandedSelectors.isNotEmpty()) {
                                parseBlocks(
                                    css = item.body,
                                    mediaHeader = mediaHeader,
                                    parsedMediaQuery = mediaQuery,
                                    ctx = ctx,
                                    parentSelectors = expandedSelectors,
                                    activeLayerName = activeLayerName,
                                    activeLayerOrder = activeLayerOrder,
                                    activeContainerQuery = activeContainerQuery
                                )
                            }
                        }
                    }
                }
            }
            return
        }

        val len = css.length
        var i = 0
        while (i < len) {
            while (i < len && (css[i].isWhitespace() || css[i] == ';' || css[i] == '\uFEFF')) i++
            if (i >= len) break

            var inSingle = false
            var inDouble = false
            var braceIdx = -1
            var semiIdx = -1
            var j = i
            while (j < len) {
                val ch = css[j]
                when {
                    ch == '\\' -> j += if (j + 1 < len) 2 else 1
                    ch == '\'' && !inDouble -> { inSingle = !inSingle; j++ }
                    ch == '"' && !inSingle -> { inDouble = !inDouble; j++ }
                    !inSingle && !inDouble && ch == '{' -> {
                        braceIdx = j
                        break
                    }
                    !inSingle && !inDouble && ch == ';' -> {
                        semiIdx = j
                        break
                    }
                    else -> j++
                }
            }
            if (braceIdx == -1) {
                if (semiIdx != -1) {
                    val stmt = css.substring(i, semiIdx).trim()
                    if (stmt.startsWith("@layer", ignoreCase = true)) {
                        val layerDecls = stmt.substring(6).split(',')
                        for (rawLayer in layerDecls) {
                            val name = rawLayer.trim()
                            if (name.isNotEmpty()) {
                                val fullName = if (activeLayerName != null) "$activeLayerName.$name" else name
                                ctx.registerLayer(fullName)
                            }
                        }
                    }
                    i = semiIdx + 1
                } else {
                    i = len
                }
                continue
            }

            val header = css.substring(i, braceIdx).trim()
            val closeBrace = findMatchingBrace(css, braceIdx)
            val body = if (closeBrace > braceIdx) css.substring(braceIdx + 1, closeBrace) else ""
            i = if (closeBrace != -1) closeBrace + 1 else len

            if (header.isEmpty()) continue
            if (header.startsWith("@")) {
                dispatchAtRuleBlock(
                    header = header,
                    body = body,
                    mediaHeader = mediaHeader,
                    parsedMediaQuery = mediaQuery,
                    ctx = ctx,
                    parentSelectors = parentSelectors,
                    activeLayerName = activeLayerName,
                    activeLayerOrder = activeLayerOrder,
                    activeContainerQuery = activeContainerQuery
                )
                continue
            }

            val expandedSelectors = expandNestedSelectorHeaders(parentSelectors, header)
            if (expandedSelectors.isEmpty()) continue
            parseBlocks(
                css = body,
                mediaHeader = mediaHeader,
                parsedMediaQuery = mediaQuery,
                ctx = ctx,
                parentSelectors = expandedSelectors,
                activeLayerName = activeLayerName,
                activeLayerOrder = activeLayerOrder,
                activeContainerQuery = activeContainerQuery
            )
        }
    }

    private fun expandNestedSelectorHeaders(parentSelectors: List<String>, rawHeader: String): List<String> {
        val ownSelectors = splitTopLevelCommas(rawHeader).map { it.trim() }.filter { it.isNotEmpty() }
        if (parentSelectors.isEmpty()) return ownSelectors
        val parentHasPseudoElement = parentSelectors.any { "::" in it }
        if (parentSelectors.size > 1 && !parentHasPseudoElement) {
            val isWrapper = ":is(${parentSelectors.joinToString(", ")})"
            return ownSelectors.map { n ->
                if ('&' in n) n.replace("&", isWrapper) else "$isWrapper $n"
            }
        }
        val out = ArrayList<String>(parentSelectors.size * ownSelectors.size)
        for (p in parentSelectors) {
            for (n in ownSelectors) {
                if ('&' in n) {
                    val needsIsWrap = p.firstOrNull()?.isLetter() == true && run {
                        val idx = n.indexOf('&')
                        idx > 0 && (n[idx - 1].isLetterOrDigit() || n[idx - 1] == '-' || n[idx - 1] == '_')
                    }
                    val replacement = if (needsIsWrap) ":is($p)" else p
                    out.add(n.replace("&", replacement))
                } else {
                    out.add("$p $n")
                }
            }
        }
        return out
    }

    private fun splitNestedBodyItems(body: String): List<NestedBodyItem> {
        val items = ArrayList<NestedBodyItem>()
        val pendingDecls = StringBuilder()
        var i = 0
        val len = body.length
        fun flushDecls() {
            val text = pendingDecls.toString()
            if (text.isNotBlank()) {
                items.add(NestedBodyItem.Decls(text))
            }
            pendingDecls.setLength(0)
        }
        while (i < len) {
            while (i < len && (body[i].isWhitespace() || body[i] == ';')) i++
            if (i >= len) break
            var inSingle = false
            var inDouble = false
            var paren = 0
            var braceIdx = -1
            var semiIdx = -1
            var j = i
            while (j < len) {
                val ch = body[j]
                when {
                    ch == '\\' -> j += if (j + 1 < len) 2 else 1
                    ch == '\'' && !inDouble -> { inSingle = !inSingle; j++ }
                    ch == '"' && !inSingle -> { inDouble = !inDouble; j++ }
                    !inSingle && !inDouble && ch == '(' -> { paren++; j++ }
                    !inSingle && !inDouble && ch == ')' -> { if (paren > 0) paren--; j++ }
                    !inSingle && !inDouble && paren == 0 && ch == '{' -> {
                        braceIdx = j
                        break
                    }
                    !inSingle && !inDouble && paren == 0 && ch == ';' -> {
                        semiIdx = j
                        break
                    }
                    else -> j++
                }
            }
            if (braceIdx != -1) {
                val nHeader = body.substring(i, braceIdx).trim()
                val close = findMatchingBrace(body, braceIdx)
                val nBody = if (close > braceIdx) body.substring(braceIdx + 1, close) else ""
                if (nHeader.isNotEmpty()) {
                    flushDecls()
                    items.add(NestedBodyItem.Block(nHeader, nBody))
                }
                i = if (close != -1) close + 1 else len
            } else {
                val end = if (semiIdx != -1) semiIdx else len
                val stmt = body.substring(i, end).trim()
                if (stmt.isNotEmpty()) {
                    pendingDecls.append(stmt).append(';')
                }
                i = if (semiIdx != -1) semiIdx + 1 else len
            }
        }
        flushDecls()
        return items
    }

    private fun parseDescriptorMap(body: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val len = body.length
        var start = 0
        var paren = 0
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i <= len) {
            val atEnd = i == len
            val ch = if (!atEnd) body[i] else ';'
            if (!atEnd) {
                if (ch == '\\') { i += if (i + 1 < len) 2 else 1; continue }
                if (ch == '\'' && !inDouble) { inSingle = !inSingle; i++; continue }
                if (ch == '"' && !inSingle) { inDouble = !inDouble; i++; continue }
                if (!inSingle && !inDouble) {
                    if (ch == '(') { paren++; i++; continue }
                    if (ch == ')' && paren > 0) { paren--; i++; continue }
                }
            }
            if ((ch == ';' && !inSingle && !inDouble && paren == 0) || atEnd) {
                val decl = body.substring(start, i).trim()
                start = i + 1
                val colon = decl.indexOf(':')
                if (colon > 0) {
                    val k = decl.substring(0, colon).trim().lowercase()
                    val v = decl.substring(colon + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) {
                        out[k] = v
                    }
                }
            }
            i++
        }
        return out
    }

    private fun combineContainerQueries(parent: String?, child: String?): String? {
        val p = parent?.trim()?.takeIf { it.isNotEmpty() }
        val c = child?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            p == null -> c
            c == null -> p
            else -> "$p && $c"
        }
    }

    private fun evaluateSupportsCondition(rawCondition: String): Boolean {
        val cond = rawCondition.trim()
        if (cond.isEmpty()) return true
        if (cond.startsWith("not ", ignoreCase = true)) {
            return !evaluateSupportsCondition(cond.substring(4))
        }
        val orParts = splitSupportsLogical(cond, "or")
        if (orParts.size > 1) {
            return orParts.any { evaluateSupportsCondition(it) }
        }
        val andParts = splitSupportsLogical(cond, "and")
        if (andParts.size > 1) {
            return andParts.all { evaluateSupportsCondition(it) }
        }
        if (cond.startsWith("(") && cond.endsWith(")")) {
            val inner = cond.substring(1, cond.length - 1).trim()
            val colonIdx = findTopLevelColon(inner)
            if (colonIdx <= 0) {
                return evaluateSupportsCondition(inner)
            }
            val prop = inner.substring(0, colonIdx).trim().lowercase()
            val rawVal = inner.substring(colonIdx + 1).trim()
            if (prop.startsWith("--")) return rawVal.isNotEmpty()
            val testStyle = ComponentStyle()
            val deferred = ArrayList<WebDeferredVarDecl>()
            val custom = LinkedHashMap<String, String>()
            val extra = LinkedHashMap<String, String>()
            val extraImp = LinkedHashSet<String>()
            compileInlineDeclarations(
                rawInlineCss = "$prop:$rawVal",
                targetStyle = testStyle,
                deferredOut = deferred,
                customPropsOut = custom,
                extraDeclsOut = extra,
                extraImportantOut = extraImp
            )
            if (!testStyle.isEmpty() || deferred.isNotEmpty() || custom.isNotEmpty()) return true
            return prop in KNOWN_SUPPORTED_EXTRA_PROPS
        }
        if (cond.startsWith("selector(", ignoreCase = true) && cond.endsWith(")")) {
            val innerSel = cond.substring(9, cond.length - 1).trim()
            val compiled = compileSelectorList(innerSel)
            return compiled.isNotEmpty() && compiled.none { sel ->
                sel.compounds.any { (it.pseudoMask and WebCompiledCompound.PSEUDO_UNKNOWN_NEVER) != 0L }
            }
        }
        return false
    }

    private fun splitSupportsLogical(expr: String, keyword: String): List<String> {
        val out = ArrayList<String>()
        var paren = 0
        var quote: Char? = null
        var start = 0
        var i = 0
        val kwLen = keyword.length
        while (i < expr.length) {
            val ch = expr[i]
            if (quote != null) {
                if (ch == '\\' && i + 1 < expr.length) { i += 2; continue }
                if (ch == quote) quote = null
            } else {
                when (ch) {
                    '\'', '"' -> quote = ch
                    '(' -> paren++
                    ')' -> if (paren > 0) paren--
                    else -> if (paren == 0 && ch.isWhitespace() &&
                        i + 1 + kwLen < expr.length &&
                        expr.regionMatches(i + 1, keyword, 0, kwLen, ignoreCase = true) &&
                        expr[i + 1 + kwLen].isWhitespace()
                    ) {
                        out.add(expr.substring(start, i).trim())
                        i += 1 + kwLen
                        while (i < expr.length && expr[i].isWhitespace()) i++
                        start = i
                        continue
                    }
                }
            }
            i++
        }
        out.add(expr.substring(start).trim())
        return out
    }

    private fun findTopLevelColon(s: String): Int {
        var paren = 0
        var quote: Char? = null
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (quote != null) {
                if (ch == '\\' && i + 1 < s.length) { i += 2; continue }
                if (ch == quote) quote = null
            } else {
                when (ch) {
                    '\'', '"' -> quote = ch
                    '(' -> paren++
                    ')' -> if (paren > 0) paren--
                    ':' -> if (paren == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private fun parseKeyframeBlock(name: String, body: String): WebCompiledKeyframe? {
        val stops = ArrayList<WebCompiledKeyframeStop>()
        var i = 0
        val len = body.length
        while (i < len) {
            while (i < len && body[i].isWhitespace()) i++
            if (i >= len) break
            val open = body.indexOf('{', i)
            if (open == -1) break
            val close = findMatchingBrace(body, open)
            if (close == -1) break
            val selectorPart = body.substring(i, open).trim()
            val declPart = body.substring(open + 1, close).trim()
            i = close + 1
            if (selectorPart.isEmpty() || declPart.isEmpty()) continue

            val staticStyle = ComponentStyle()
            val deferredDecls = ArrayList<WebDeferredVarDecl>()
            val customProps = LinkedHashMap<String, String>()
            val extraDecls = LinkedHashMap<String, String>()
            val extraImportant = LinkedHashSet<String>()
            compileInlineDeclarations(declPart, staticStyle, deferredDecls, customProps, extraDecls, extraImportant)
            if (customProps.isNotEmpty()) {
                extraDecls.putAll(customProps)
            }
            if (staticStyle.isEmpty() && deferredDecls.isEmpty() && extraDecls.isEmpty()) continue

            for (rawStop in selectorPart.split(KEYFRAME_SPLIT_REGEX)) {
                val frac = parseKeyframeOffsetFraction(rawStop) ?: continue
                stops.add(
                    WebCompiledKeyframeStop(
                        offsetFraction = frac,
                        staticStyle = staticStyle,
                        deferredDecls = deferredDecls,
                        extraDecls = extraDecls
                    )
                )
            }
        }
        if (stops.isEmpty()) return null
        return WebCompiledKeyframe(name = name, stops = stops.sortedBy { it.offsetFraction })
    }

    private fun parseKeyframeOffsetFraction(rawStop: String): Float? {
        val norm = rawStop.trim().lowercase()
        return when (norm) {
            "from" -> 0f
            "to" -> 1f
            else -> if (norm.endsWith("%")) {
                norm.dropLast(1).toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f)
            } else {
                norm.toFloatOrNull()?.coerceIn(0f, 1f)
            }
        }
    }

    /**
     * Parses a CSS selector list (`div.a > span, #hero:hover::before`) into pre-parsed [WebCompiledSelector] instances.
     */
    fun compileSelectorList(
        selectorListText: String,
        allowLeadingCombinator: Boolean = false
    ): List<WebCompiledSelector> {
        val parts = splitTopLevelCommas(selectorListText)
        if (parts.isEmpty()) return emptyList()
        val out = ArrayList<WebCompiledSelector>(parts.size)
        for (raw in parts) {
            val trimmed = raw.trim().trimStart('\uFEFF')
            if (trimmed.isEmpty()) continue
            compileSingleSelector(trimmed, allowLeadingCombinator)?.let { out.add(it) }
        }
        return out
    }

    private fun compileSingleSelector(
        rawSelector: String,
        allowLeadingCombinator: Boolean
    ): WebCompiledSelector? {
        var remaining = rawSelector.trim().trimStart('\uFEFF')
        var leadingCombinator: Char? = null
        if (allowLeadingCombinator && remaining.isNotEmpty() && (remaining[0] == '>' || remaining[0] == '+' || remaining[0] == '~')) {
            leadingCombinator = remaining[0]
            remaining = remaining.substring(1).trim()
        }
        val tokens = tokenizeSelectorChain(remaining) ?: return null
        if (tokens.isEmpty()) return null

        val compounds = ArrayList<WebCompiledCompound>()
        val combinators = ArrayList<Char>()
        var specIds = 0
        var specAttrs = 0
        var specTypes = 0
        var lastExpectsCompound = true

        for ((idx, tok) in tokens.withIndex()) {
            if (tok == ">" || tok == "+" || tok == "~") {
                if (lastExpectsCompound) return null
                combinators.add(tok[0])
                lastExpectsCompound = true
            } else {
                if (!lastExpectsCompound) {
                    combinators.add(' ')
                }
                val (compound, idC, attrC, typeC) = parseCompound(tok) ?: return null
                // Pseudo-element only valid on final compound in standard CSS
                if (compound.pseudoElement != null && idx != tokens.lastIndex) {
                    // Preserve compound but do not reject completely if future chains occur
                }
                compounds.add(compound)
                specIds += idC
                specAttrs += attrC
                specTypes += typeC
                lastExpectsCompound = false
            }
        }
        if (lastExpectsCompound || compounds.isEmpty() || combinators.size != compounds.size - 1) {
            return null
        }

        val lastCompound = compounds.last()
        val hasHostPseudo = (lastCompound.pseudoMask and WebCompiledCompound.PSEUDO_HOST) != 0L
        val (bucketKind, bucketKey) = when {
            hasHostPseudo -> WebCompiledSelector.BUCKET_UNIVERSAL to null
            lastCompound.ids.isNotEmpty() -> WebCompiledSelector.BUCKET_ID to lastCompound.ids.first()
            lastCompound.classes.isNotEmpty() -> WebCompiledSelector.BUCKET_CLASS to lastCompound.classes.first()
            lastCompound.tagName != null -> WebCompiledSelector.BUCKET_TAG to lastCompound.tagName
            else -> WebCompiledSelector.BUCKET_UNIVERSAL to null
        }

        return WebCompiledSelector(
            compounds = compounds,
            combinators = combinators,
            specificityIds = specIds,
            specificityAttrs = specAttrs,
            specificityTypes = specTypes,
            bucketKind = bucketKind,
            bucketKey = bucketKey,
            pseudoElement = lastCompound.pseudoElement,
            leadingCombinator = leadingCombinator,
            rawSelectorText = rawSelector
        )
    }

    private data class ParsedCompoundResult(
        val compound: WebCompiledCompound,
        val idsCount: Int,
        val attrsCount: Int,
        val typesCount: Int
    )

    private fun parseCompound(rawCompound: String): ParsedCompoundResult? {
        var i = 0
        val len = rawCompound.length
        if (len == 0) return null

        var tagName: String? = null
        val ids = ArrayList<String>()
        val classes = ArrayList<String>()
        val attributes = ArrayList<CssAttributeMatcher>()
        var pseudoMask = 0L
        val nthMatchers = ArrayList<WebCompiledNthMatcher>()
        val notSelectors = ArrayList<WebCompiledSelector>()
        val isSelectorGroups = ArrayList<List<WebCompiledSelector>>()
        val whereSelectorGroups = ArrayList<List<WebCompiledSelector>>()
        val hasSelectorGroups = ArrayList<List<WebCompiledSelector>>()
        val hostSelectors = ArrayList<WebCompiledSelector>()
        val slottedSelectors = ArrayList<WebCompiledSelector>()
        var pseudoElement: String? = null

        var specIds = 0
        var specAttrs = 0
        var specTypes = 0

        fun compileFunctionalInner(
            rawArg: String?,
            allowLeadingCombinator: Boolean = false,
            addSpecificity: Boolean = true
        ): List<WebCompiledSelector>? {
            val inner = rawArg?.let {
                compileSelectorList(it, allowLeadingCombinator = allowLeadingCombinator)
            }.orEmpty()
            if (inner.isEmpty()) {
                pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_UNKNOWN_NEVER
                return null
            }
            if (addSpecificity) {
                val maxInner = inner.maxOrNull()
                if (maxInner != null) {
                    specIds += maxInner.specificityIds
                    specAttrs += maxInner.specificityAttrs
                    specTypes += maxInner.specificityTypes
                }
            }
            return inner
        }

        fun compileFunctionalSelectorArg(
            rawArg: String?,
            target: MutableList<WebCompiledSelector>,
            allowLeadingCombinator: Boolean = false,
            addSpecificity: Boolean = true
        ) {
            compileFunctionalInner(rawArg, allowLeadingCombinator, addSpecificity)?.let(target::addAll)
        }

        if (rawCompound[0] == '*') {
            i = 1
        } else if (rawCompound[0].isLetter() || rawCompound[0] == '_' || rawCompound[0] == '-' ||
            rawCompound[0] == '\\' || rawCompound[0].code >= 0x80
        ) {
            val start = i
            i = scanCssIdent(rawCompound, i)
            val parsedTag = unescapeIdent(rawCompound.substring(start, i)).lowercase()
            if (parsedTag.isEmpty()) return null
            tagName = parsedTag
            specTypes += 1
        }

        while (i < len) {
            when (rawCompound[i]) {
                '#' -> {
                    i++
                    val start = i
                    i = scanCssIdent(rawCompound, i)
                    val idVal = unescapeIdent(rawCompound.substring(start, i))
                    if (idVal.isEmpty()) return null
                    ids.add(idVal)
                    specIds += 1
                }
                '.' -> {
                    i++
                    val start = i
                    i = scanCssIdent(rawCompound, i)
                    val clsVal = unescapeIdent(rawCompound.substring(start, i))
                    if (clsVal.isEmpty()) return null
                    classes.add(clsVal)
                    specAttrs += 1
                }
                '[' -> {
                    val close = findMatchingBracket(rawCompound, i)
                    if (close == -1) return null
                    val attrText = rawCompound.substring(i, close + 1)
                    val matcher = CssAttributeMatcher.parse(attrText) ?: return null
                    attributes.add(matcher)
                    specAttrs += 1
                    i = close + 1
                }
                ':' -> {
                    var doubleColon = false
                    i++
                    if (i < len && rawCompound[i] == ':') {
                        doubleColon = true
                        i++
                    }
                    val start = i
                    i = scanCssIdent(rawCompound, i)
                    val pseudoName = unescapeIdent(rawCompound.substring(start, i)).lowercase()
                    if (pseudoName.isEmpty()) return null

                    var arg: String? = null
                    if (i < len && rawCompound[i] == '(') {
                        val closeParen = findMatchingParen(rawCompound, i)
                        if (closeParen == -1) return null
                        arg = rawCompound.substring(i + 1, closeParen).trim()
                        i = closeParen + 1
                    }

                    if (doubleColon && pseudoName == "slotted") {
                        pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_SLOTTED
                        specAttrs += 1
                        compileFunctionalSelectorArg(arg, slottedSelectors)
                        continue
                    }

                    if (doubleColon || pseudoName == "before" || pseudoName == "after" || pseudoName == "placeholder" ||
                        pseudoName == "-webkit-input-placeholder" || pseudoName == "-moz-placeholder" || pseudoName == "-ms-input-placeholder" ||
                        pseudoName == "first-line" || pseudoName == "first-letter" || pseudoName == "selection"
                    ) {
                        pseudoElement = when (pseudoName) {
                            "-webkit-input-placeholder", "-moz-placeholder", "-ms-input-placeholder" -> "placeholder"
                            else -> pseudoName
                        }
                        specTypes += 1
                        continue
                    }

                    when (pseudoName) {
                        "root" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_ROOT
                            specAttrs += 1
                        }
                        "scope" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_SCOPE
                            specAttrs += 1
                        }
                        "empty" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_EMPTY
                            specAttrs += 1
                        }
                        "hover" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_HOVER
                            specAttrs += 1
                        }
                        "focus" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_FOCUS
                            specAttrs += 1
                        }
                        "focus-visible" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_FOCUS_VISIBLE
                            specAttrs += 1
                        }
                        "focus-within" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_FOCUS_WITHIN
                            specAttrs += 1
                        }
                        "active" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_ACTIVE
                            specAttrs += 1
                        }
                        "checked" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_CHECKED
                            specAttrs += 1
                        }
                        "indeterminate" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_INDETERMINATE
                            specAttrs += 1
                        }
                        "disabled" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_DISABLED
                            specAttrs += 1
                        }
                        "enabled" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_ENABLED
                            specAttrs += 1
                        }
                        "required" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_REQUIRED
                            specAttrs += 1
                        }
                        "optional" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_OPTIONAL
                            specAttrs += 1
                        }
                        "valid" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_VALID
                            specAttrs += 1
                        }
                        "invalid" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_INVALID
                            specAttrs += 1
                        }
                        "in-range" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_IN_RANGE
                            specAttrs += 1
                        }
                        "out-of-range" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_OUT_OF_RANGE
                            specAttrs += 1
                        }
                        "read-write" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_READ_WRITE
                            specAttrs += 1
                        }
                        "read-only" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_READ_ONLY
                            specAttrs += 1
                        }
                        "link" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_LINK
                            specAttrs += 1
                        }
                        "first-child" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_FIRST_CHILD
                            specAttrs += 1
                        }
                        "last-child" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_LAST_CHILD
                            specAttrs += 1
                        }
                        "only-child" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_ONLY_CHILD
                            specAttrs += 1
                        }
                        "first-of-type" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_FIRST_OF_TYPE
                            specAttrs += 1
                        }
                        "last-of-type" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_LAST_OF_TYPE
                            specAttrs += 1
                        }
                        "only-of-type" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_ONLY_OF_TYPE
                            specAttrs += 1
                        }
                        "host" -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_HOST
                            specAttrs += 1
                            if (arg != null) {
                                compileFunctionalSelectorArg(arg, hostSelectors)
                            }
                        }
                        "nth-child", "nth-last-child", "nth-of-type", "nth-last-of-type" -> {
                            specAttrs += 1
                            val fromEnd = pseudoName == "nth-last-child" || pseudoName == "nth-last-of-type"
                            val sameType = pseudoName == "nth-of-type" || pseudoName == "nth-last-of-type"
                            val matcher = parseNthMatcher(arg.orEmpty(), fromEnd, sameType)
                            if (matcher != null) {
                                nthMatchers.add(matcher)
                                val maxFilter = matcher.filterSelectors.maxOrNull()
                                if (maxFilter != null) {
                                    specIds += maxFilter.specificityIds
                                    specAttrs += maxFilter.specificityAttrs
                                    specTypes += maxFilter.specificityTypes
                                }
                            } else {
                                pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_UNKNOWN_NEVER
                            }
                        }
                        "not" -> compileFunctionalSelectorArg(arg, notSelectors)
                        "is" -> compileFunctionalInner(arg)?.let(isSelectorGroups::add)
                        "where" -> compileFunctionalInner(arg, addSpecificity = false)?.let(whereSelectorGroups::add)
                        "has" -> compileFunctionalInner(arg, allowLeadingCombinator = true)?.let(hasSelectorGroups::add)
                        else -> {
                            pseudoMask = pseudoMask or WebCompiledCompound.PSEUDO_UNKNOWN_NEVER
                            specAttrs += 1
                        }
                    }
                }
                else -> return null
            }
        }

        return ParsedCompoundResult(
            compound = WebCompiledCompound(
                tagName = tagName,
                ids = ids,
                classes = classes,
                attributes = attributes,
                pseudoMask = pseudoMask,
                nthMatchers = nthMatchers,
                notSelectors = notSelectors,
                isSelectorGroups = isSelectorGroups,
                whereSelectorGroups = whereSelectorGroups,
                hasSelectorGroups = hasSelectorGroups,
                hostSelectors = hostSelectors,
                slottedSelectors = slottedSelectors,
                pseudoElement = pseudoElement
            ),
            idsCount = specIds,
            attrsCount = specAttrs,
            typesCount = specTypes
        )
    }

    private fun parseNthMatcher(
        rawArg: String,
        fromEnd: Boolean,
        sameType: Boolean
    ): WebCompiledNthMatcher? {
        val trimmed = rawArg.trim()
        if (trimmed.isEmpty()) return null

        val ofMatch = if (!sameType) {
            findTopLevelOfKeyword(trimmed)
        } else {
            -1
        }
        val formulaPart = if (ofMatch >= 0) trimmed.substring(0, ofMatch).trim() else trimmed
        val filterPart = if (ofMatch >= 0) trimmed.substring(ofMatch + 2).trim() else null

        val ab = parseAnPlusB(formulaPart) ?: return null
        val filterSelectors = if (filterPart != null) {
            compileSelectorList(filterPart).ifEmpty { return null }
        } else {
            emptyList()
        }
        return WebCompiledNthMatcher(
            a = ab.first,
            b = ab.second,
            fromEnd = fromEnd,
            sameType = sameType,
            filterSelectors = filterSelectors
        )
    }

    private fun findTopLevelOfKeyword(expr: String): Int {
        var paren = 0
        var bracket = 0
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < expr.length) {
            val ch = expr[i]
            when {
                ch == '\\' -> {
                    i += if (i + 1 < expr.length) 2 else 1
                    continue
                }
                ch == '\'' && !inDouble -> inSingle = !inSingle
                ch == '"' && !inSingle -> inDouble = !inDouble
                !inSingle && !inDouble && ch == '(' -> paren++
                !inSingle && !inDouble && ch == ')' -> if (paren > 0) paren--
                !inSingle && !inDouble && ch == '[' -> bracket++
                !inSingle && !inDouble && ch == ']' -> if (bracket > 0) bracket--
                !inSingle && !inDouble && paren == 0 && bracket == 0 &&
                    i > 0 && expr[i - 1].isWhitespace() &&
                    (ch == 'o' || ch == 'O') && i + 2 < expr.length &&
                    (expr[i + 1] == 'f' || expr[i + 1] == 'F') && expr[i + 2].isWhitespace() -> {
                    return i
                }
            }
            i++
        }
        return -1
    }

    private fun parseAnPlusB(raw: String): Pair<Int, Int>? {
        val norm = raw.trim().lowercase().replace(" ", "")
        return when (norm) {
            "odd" -> 2 to 1
            "even" -> 2 to 0
            else -> {
                val nIdx = norm.indexOf('n')
                if (nIdx == -1) {
                    val b = norm.toIntOrNull() ?: return null
                    0 to b
                } else {
                    val aPart = norm.substring(0, nIdx)
                    val a = when (aPart) {
                        "", "+" -> 1
                        "-" -> -1
                        else -> aPart.toIntOrNull() ?: return null
                    }
                    val rest = norm.substring(nIdx + 1)
                    val b = if (rest.isEmpty()) 0 else rest.toIntOrNull() ?: return null
                    a to b
                }
            }
        }
    }

    /**
     * Compiles CSS declarations inside [rawInlineCss] directly into [targetStyle] (for static values),
     * [deferredOut] (for `var(...)`, `inherit`/`initial`/`unset`, or `currentColor`),
     * [customPropsOut] (for `--*`), and [extraDeclsOut]/[extraImportantOut] (for non-ComponentStyle web props).
     */
    fun compileInlineDeclarations(
        rawInlineCss: String,
        targetStyle: ComponentStyle,
        deferredOut: MutableList<WebDeferredVarDecl>,
        customPropsOut: MutableMap<String, String>,
        extraDeclsOut: MutableMap<String, String>,
        extraImportantOut: MutableSet<String>
    ) {
        if (rawInlineCss.isBlank()) return
        val stripped = stripComments(rawInlineCss)
        var start = 0
        var paren = 0
        var inSingle = false
        var inDouble = false
        val len = stripped.length
        var i = 0
        while (i <= len) {
            val atEnd = i == len
            val ch = if (!atEnd) stripped[i] else ';'
            if (!atEnd) {
                if (ch == '\\') {
                    i += if (i + 1 < len) 2 else 1
                    continue
                }
                if (ch == '\'' && !inDouble) {
                    inSingle = !inSingle
                    i++
                    continue
                }
                if (ch == '"' && !inSingle) {
                    inDouble = !inDouble
                    i++
                    continue
                }
                if (!inSingle && !inDouble) {
                    if (ch == '(') {
                        paren++
                        i++
                        continue
                    }
                    if (ch == ')' && paren > 0) {
                        paren--
                        i++
                        continue
                    }
                }
            }
            if ((ch == ';' && !inSingle && !inDouble && paren == 0) || atEnd) {
                val decl = stripped.substring(start, i).trim()
                start = i + 1
                if (decl.isEmpty()) {
                    i++
                    continue
                }
                val colon = decl.indexOf(':')
                if (colon <= 0) {
                    i++
                    continue
                }
                val rawName = decl.substring(0, colon).trim()
                val rawValWithImp = decl.substring(colon + 1).trim()
                if (rawName.isEmpty() || rawValWithImp.isEmpty()) {
                    i++
                    continue
                }

                val important = '!' in rawValWithImp && IMPORTANT_SUFFIX_REGEX.containsMatchIn(rawValWithImp)
                val cleanVal = if (important) {
                    rawValWithImp.replace(IMPORTANT_SUFFIX_REGEX, "").trim()
                } else {
                    rawValWithImp
                }
                if (cleanVal.isEmpty()) {
                    i++
                    continue
                }

                if (rawName.startsWith("--")) {
                    customPropsOut[rawName] = cleanVal
                    i++
                    continue
                }

                val normName = rawName.lowercase()
                val lowerVal = cleanVal.lowercase()
                val hasParens = '(' in cleanVal
                val hasVar = hasParens && "var" in lowerVal && HAS_VAR_REGEX.containsMatchIn(cleanVal)
                val needsDefer = hasVar ||
                    lowerVal in DEFERRED_KEYWORDS ||
                    "currentcolor" in lowerVal ||
                    requiresDynamicThemeEvaluation(cleanVal)
                if (needsDefer) {
                    val tokens = if (hasVar) {
                        tokenizeVarExpression(cleanVal)
                    } else {
                        listOf(WebDeferredVarToken.Literal(cleanVal))
                    }
                    val hasMath = hasParens &&
                        ("calc" in lowerVal || "min" in lowerVal || "max" in lowerVal || "clamp" in lowerVal) &&
                        HAS_MATH_REGEX.containsMatchIn(cleanVal)
                    deferredOut.add(
                        WebDeferredVarDecl(
                            propertyName = normName,
                            cssProperty = CssProperty.fromCssName(normName),
                            important = important,
                            rawValue = cleanVal,
                            tokens = tokens,
                            hasMathFunc = hasMath
                        )
                    )
                } else {
                    parseStaticDeclaration(
                        targetStyle = targetStyle,
                        extraDecls = extraDeclsOut,
                        extraImportant = extraImportantOut,
                        rawName = normName,
                        rawValue = cleanVal,
                        important = important
                    )
                }
            }
            i++
        }
    }

    /**
     * Parses a concrete (already `var(...)`-resolved) CSS declaration directly into [targetStyle]
     * or [extraDecls] without producing CSS strings.
     */
    fun parseStaticDeclaration(
        targetStyle: ComponentStyle,
        extraDecls: MutableMap<String, String>,
        extraImportant: MutableSet<String>,
        rawName: String,
        rawValue: String,
        important: Boolean,
        expandShorthands: Boolean = true
    ) {
        val name = rawName.trim().lowercase()
        val value = rawValue.trim()
        if (name.isEmpty() || value.isEmpty()) return

        fun applyBlock(block: ComponentStyle.() -> Unit) {
            if (important) {
                targetStyle.important(block)
            } else {
                targetStyle.update(block)
            }
        }

        fun recordExtra(propName: String = name, propVal: String = value) {
            extraDecls[propName] = propVal
            if (important) {
                extraImportant.add(propName)
            } else {
                extraImportant.remove(propName)
            }
        }

        if (expandShorthands && tryApplyShorthand(targetStyle, ::recordExtra, name, value, important)) {
            return
        }

        var appliedToTyped = true
        when (name) {
            "background-color" -> parseCssColor(value)?.let { applyBlock { backgroundColor = it } } ?: run { appliedToTyped = false }
            "background-image" -> {
                val parsed = parseBackgroundImageValue(value)
                if (parsed != null) applyBlock { backgroundImage = parsed } else appliedToTyped = false
            }
            "background-size" -> CssBackgroundSize.parse(value)?.let { applyBlock { backgroundSize = it } } ?: run { appliedToTyped = false }
            "background-position" -> CssBackgroundPosition.parse(value)?.let { applyBlock { backgroundPosition = it } } ?: run { appliedToTyped = false }
            "background-repeat" -> CssBackgroundRepeat.fromCss(value)?.let { applyBlock { backgroundRepeat = it } } ?: run { appliedToTyped = false }
            "background-attachment" -> CssBackgroundAttachment.fromCss(value)?.let { applyBlock { backgroundAttachment = it } } ?: run { appliedToTyped = false }
            "background-clip" -> CssBackgroundClip.fromCss(value)?.let { applyBlock { backgroundClip = it } } ?: run { appliedToTyped = false }
            "background-origin" -> CssBackgroundOrigin.fromCss(value)?.let { applyBlock { backgroundOrigin = it } } ?: run { appliedToTyped = false }
            "color" -> parseCssColor(value)?.let { applyBlock { color = it } } ?: run { appliedToTyped = false }
            "accent-color" -> parseCssColor(value)?.let { applyBlock { accentColor = it } } ?: run { appliedToTyped = false }
            "opacity" -> parseOpacityFloat(value)?.let { applyBlock { opacity = it } } ?: run { appliedToTyped = false }
            "display" -> {
                val lowerDisp = value.lowercase()
                val disp = parseDisplayValue(value)
                if (disp != null) {
                    applyBlock { display = disp }
                    if (lowerDisp == "list-item" || lowerDisp == "flow-root" ||
                        lowerDisp == "table-header-group" || lowerDisp == "table-row-group" ||
                        lowerDisp == "table-footer-group" || lowerDisp == "table-caption"
                    ) {
                        recordExtra("display", lowerDisp)
                    } else {
                        extraDecls.remove("display")
                        extraImportant.remove("display")
                    }
                } else {
                    recordExtra("display", lowerDisp)
                }
            }
            "visibility" -> CssVisibility.fromCss(value)?.let { applyBlock { visibility = it } } ?: run { appliedToTyped = false }
            "position" -> CssPosition.fromCss(value)?.let { applyBlock { position = it } } ?: run { appliedToTyped = false }
            "top" -> parseLengthValue(value)?.let { applyBlock { top = it } } ?: run { appliedToTyped = false }
            "right" -> parseLengthValue(value)?.let { applyBlock { right = it } } ?: run { appliedToTyped = false }
            "bottom" -> parseLengthValue(value)?.let { applyBlock { bottom = it } } ?: run { appliedToTyped = false }
            "left" -> parseLengthValue(value)?.let { applyBlock { left = it } } ?: run { appliedToTyped = false }
            "width" -> parseLengthValue(value)?.let { applyBlock { width = it } } ?: run { appliedToTyped = false }
            "height" -> parseLengthValue(value)?.let { applyBlock { height = it } } ?: run { appliedToTyped = false }
            "min-width" -> parseLengthValue(value)?.let { applyBlock { minWidth = it } } ?: run { appliedToTyped = false }
            "min-height" -> parseLengthValue(value)?.let { applyBlock { minHeight = it } } ?: run { appliedToTyped = false }
            "max-width" -> parseLengthValue(value)?.let { applyBlock { maxWidth = it } } ?: run { appliedToTyped = false }
            "max-height" -> parseLengthValue(value)?.let { applyBlock { maxHeight = it } } ?: run { appliedToTyped = false }
            "margin-top" -> parseLengthValue(value)?.let { applyBlock { marginTop = it } } ?: run { appliedToTyped = false }
            "margin-right" -> parseLengthValue(value)?.let { applyBlock { marginRight = it } } ?: run { appliedToTyped = false }
            "margin-bottom" -> parseLengthValue(value)?.let { applyBlock { marginBottom = it } } ?: run { appliedToTyped = false }
            "margin-left" -> parseLengthValue(value)?.let { applyBlock { marginLeft = it } } ?: run { appliedToTyped = false }
            "padding-top" -> parseLengthValue(value)?.let { applyBlock { paddingTop = it } } ?: run { appliedToTyped = false }
            "padding-right" -> parseLengthValue(value)?.let { applyBlock { paddingRight = it } } ?: run { appliedToTyped = false }
            "padding-bottom" -> parseLengthValue(value)?.let { applyBlock { paddingBottom = it } } ?: run { appliedToTyped = false }
            "padding-left" -> parseLengthValue(value)?.let { applyBlock { paddingLeft = it } } ?: run { appliedToTyped = false }
            "box-sizing" -> CssBoxSizing.fromCss(value)?.let { applyBlock { boxSizing = it } } ?: run { appliedToTyped = false }
            "float" -> CssFloat.fromCss(value)?.let { applyBlock { floatSide = it } } ?: run { appliedToTyped = false }
            "clear" -> CssClear.fromCss(value)?.let { applyBlock { clearSide = it } } ?: run { appliedToTyped = false }
            "border-width" -> CssEdgeLengths.parse(value)?.let { edges ->
                applyBlock {
                    borderWidth = edges
                    borderTopWidth = edges.top
                    borderRightWidth = edges.right
                    borderBottomWidth = edges.bottom
                    borderLeftWidth = edges.left
                }
            } ?: run { appliedToTyped = false }
            "border-top-width" -> parseBorderWidthLength(value)?.let { applyBlock { borderTopWidth = it } } ?: run { appliedToTyped = false }
            "border-right-width" -> parseBorderWidthLength(value)?.let { applyBlock { borderRightWidth = it } } ?: run { appliedToTyped = false }
            "border-bottom-width" -> parseBorderWidthLength(value)?.let { applyBlock { borderBottomWidth = it } } ?: run { appliedToTyped = false }
            "border-left-width" -> parseBorderWidthLength(value)?.let { applyBlock { borderLeftWidth = it } } ?: run { appliedToTyped = false }
            "border-style" -> {
                val tokens = splitWhitespacePreservingParens(value)
                when (tokens.size) {
                    1 -> CssBorderStyle.fromCss(tokens[0])?.let { st ->
                        applyBlock {
                            borderStyle = st
                            borderTopStyle = st
                            borderRightStyle = st
                            borderBottomStyle = st
                            borderLeftStyle = st
                        }
                    } ?: run { appliedToTyped = false }
                    in 2..4 -> {
                        val parsed = tokens.mapNotNull { CssBorderStyle.fromCss(it) }
                        if (parsed.size == tokens.size) {
                            val top = parsed[0]
                            val right = parsed.getOrElse(1) { top }
                            val bottom = parsed.getOrElse(2) { top }
                            val left = parsed.getOrElse(3) { right }
                            applyBlock {
                                borderStyle = top
                                borderTopStyle = top
                                borderRightStyle = right
                                borderBottomStyle = bottom
                                borderLeftStyle = left
                            }
                        } else {
                            appliedToTyped = false
                        }
                    }
                    else -> appliedToTyped = false
                }
            }
            "border-top-style" -> CssBorderStyle.fromCss(value)?.let { applyBlock { borderTopStyle = it } } ?: run { appliedToTyped = false }
            "border-right-style" -> CssBorderStyle.fromCss(value)?.let { applyBlock { borderRightStyle = it } } ?: run { appliedToTyped = false }
            "border-bottom-style" -> CssBorderStyle.fromCss(value)?.let { applyBlock { borderBottomStyle = it } } ?: run { appliedToTyped = false }
            "border-left-style" -> CssBorderStyle.fromCss(value)?.let { applyBlock { borderLeftStyle = it } } ?: run { appliedToTyped = false }
            "border-color" -> {
                val tokens = splitWhitespacePreservingParens(value)
                when (tokens.size) {
                    1 -> parseCssColor(tokens[0])?.let { col ->
                        applyBlock {
                            borderColor = col
                            borderTopColor = col
                            borderRightColor = col
                            borderBottomColor = col
                            borderLeftColor = col
                        }
                    } ?: run { appliedToTyped = false }
                    in 2..4 -> {
                        val parsed = tokens.mapNotNull { parseCssColor(it) }
                        if (parsed.size == tokens.size) {
                            val top = parsed[0]
                            val right = parsed.getOrElse(1) { top }
                            val bottom = parsed.getOrElse(2) { top }
                            val left = parsed.getOrElse(3) { right }
                            applyBlock {
                                borderColor = top
                                borderTopColor = top
                                borderRightColor = right
                                borderBottomColor = bottom
                                borderLeftColor = left
                            }
                        } else {
                            appliedToTyped = false
                        }
                    }
                    else -> appliedToTyped = false
                }
            }
            "border-top-color" -> parseCssColor(value)?.let { applyBlock { borderTopColor = it } } ?: run { appliedToTyped = false }
            "border-right-color" -> parseCssColor(value)?.let { applyBlock { borderRightColor = it } } ?: run { appliedToTyped = false }
            "border-bottom-color" -> parseCssColor(value)?.let { applyBlock { borderBottomColor = it } } ?: run { appliedToTyped = false }
            "border-left-color" -> parseCssColor(value)?.let { applyBlock { borderLeftColor = it } } ?: run { appliedToTyped = false }
            "border-radius" -> {
                val mainPart = value.substringBefore('/').trim()
                val parsed = CssCornerRadii.parse(value) ?: CssCornerRadii.parse(mainPart)
                if (parsed != null) {
                    applyBlock { borderRadius = parsed }
                    if ('/' in value) recordExtra(name, value)
                } else {
                    appliedToTyped = false
                }
            }
            "inline-size" -> parseLengthValue(value)?.let { applyBlock { width = it } } ?: run { appliedToTyped = false }
            "block-size" -> parseLengthValue(value)?.let { applyBlock { height = it } } ?: run { appliedToTyped = false }
            "min-inline-size" -> parseLengthValue(value)?.let { applyBlock { minWidth = it } } ?: run { appliedToTyped = false }
            "max-inline-size" -> parseLengthValue(value)?.let { applyBlock { maxWidth = it } } ?: run { appliedToTyped = false }
            "min-block-size" -> parseLengthValue(value)?.let { applyBlock { minHeight = it } } ?: run { appliedToTyped = false }
            "max-block-size" -> parseLengthValue(value)?.let { applyBlock { maxHeight = it } } ?: run { appliedToTyped = false }
            "outline-width" -> parseBorderWidthLength(value)?.let { applyBlock { outlineWidth = it } } ?: run { appliedToTyped = false }
            "outline-style" -> CssBorderStyle.fromCss(value)?.let { applyBlock { outlineStyle = it } } ?: run { appliedToTyped = false }
            "outline-color" -> parseCssColor(value)?.let { applyBlock { outlineColor = it } } ?: run { appliedToTyped = false }
            "outline-offset" -> parseLengthValue(value)?.let { applyBlock { outlineOffset = it } } ?: run { appliedToTyped = false }
            "box-shadow" -> CssShadowList.parse(value)?.let { applyBlock { boxShadow = it } } ?: run { appliedToTyped = false }
            "text-shadow" -> CssShadowList.parse(value)?.let { applyBlock { textShadow = it } } ?: run { appliedToTyped = false }
            "font-family" -> CssFontFamily.parse(value)?.let { applyBlock { fontFamily = it } } ?: run { appliedToTyped = false }
            "font-size" -> parseFontSizeLength(value)?.let { applyBlock { fontSize = it } } ?: run { appliedToTyped = false }
            "font-weight" -> {
                val lower = value.lowercase()
                val num = when (lower) {
                    "normal" -> 400
                    "bold" -> 700
                    "lighter" -> 200
                    "bolder" -> 800
                    else -> lower.toFloatOrNull()?.roundToInt()
                }
                val fw = when {
                    num == null -> null
                    num <= 250 -> FontWeight.LIGHTER
                    num <= 350 -> FontWeight.LIGHT
                    num <= 450 -> FontWeight.NORMAL
                    num <= 550 -> FontWeight.MEDIUM
                    num <= 650 -> FontWeight.SEMIBOLD
                    num <= 750 -> FontWeight.BOLD
                    else -> FontWeight.BOLDER
                }
                if (fw != null && num != null) {
                    applyBlock {
                        fontWeight = fw
                        fontWeightNumeric = num
                    }
                } else {
                    appliedToTyped = false
                }
            }
            "font-style" -> CssFontStyle.fromCss(value)?.let { applyBlock { fontStyle = it } } ?: run { appliedToTyped = false }
            "line-height" -> CssLength.parseLineHeight(value)?.let { applyBlock { lineHeight = it } } ?: run { appliedToTyped = false }
            "letter-spacing" -> {
                val len = if (value.equals("normal", ignoreCase = true)) CssLength.NORMAL else parseLengthValue(value)
                if (len != null) applyBlock { letterSpacing = len } else appliedToTyped = false
            }
            "text-align" -> parseTextAlignment(value)?.let { applyBlock { textAlign = it } } ?: run { appliedToTyped = false }
            "text-decoration", "text-decoration-line" -> {
                val firstToken = value.lowercase().split(Regex("\\s+")).firstOrNull()
                CssTextDecoration.fromCss(firstToken)?.let { applyBlock { textDecoration = it } }
                recordExtra(name, value)
            }
            "text-transform" -> parseTextTransform(value)?.let { applyBlock { textTransform = it } } ?: run { appliedToTyped = false }
            "text-overflow" -> parseTextOverflow(value)?.let { applyBlock { textOverflow = it } } ?: run { appliedToTyped = false }
            "white-space" -> CssWhiteSpace.fromCss(value)?.let { applyBlock { whiteSpace = it } } ?: run { appliedToTyped = false }
            "word-break" -> CssWordBreak.fromCss(value)?.let { applyBlock { wordBreak = it } } ?: run { appliedToTyped = false }
            "vertical-align" -> CssVerticalAlign.fromCss(value)?.let { applyBlock { verticalAlign = it } } ?: run { appliedToTyped = false }
            "text-indent" -> parseLengthValue(value)?.let { applyBlock { textIndent = it } } ?: run { appliedToTyped = false }
            "flex-direction" -> parseFlexDirection(value)?.let { applyBlock { flexDirection = it } } ?: run { appliedToTyped = false }
            "flex-wrap" -> parseFlexWrap(value)?.let { applyBlock { flexWrap = it } } ?: run { appliedToTyped = false }
            "justify-content" -> parseJustifyContent(value)?.let { applyBlock { justifyContent = it } } ?: run { appliedToTyped = false }
            "align-items" -> parseAlignItems(value)?.let { applyBlock { alignItems = it } } ?: run { appliedToTyped = false }
            "align-self" -> parseAlignSelf(value)?.let { applyBlock { alignSelf = it } } ?: run { appliedToTyped = false }
            "align-content" -> CssAlignContent.fromCss(value)?.let { applyBlock { alignContent = it } } ?: run { appliedToTyped = false }
            "flex-grow" -> value.toFloatOrNull()?.let { applyBlock { flexGrow = it } } ?: run { appliedToTyped = false }
            "flex-shrink" -> value.toFloatOrNull()?.let { applyBlock { flexShrink = it } } ?: run { appliedToTyped = false }
            "flex-basis" -> parseLengthValue(value)?.let { applyBlock { flexBasis = it } } ?: run { appliedToTyped = false }
            "order" -> value.toIntOrNull()?.let { applyBlock { order = it } } ?: run { appliedToTyped = false }
            "row-gap" -> parseLengthValue(value)?.let { applyBlock { rowGap = it } } ?: run { appliedToTyped = false }
            "column-gap" -> parseLengthValue(value)?.let { applyBlock { columnGap = it } } ?: run { appliedToTyped = false }
            "grid-template-columns" -> CssGridTrackList.parse(value)?.let { applyBlock { gridTemplateColumns = it } } ?: run { appliedToTyped = false }
            "grid-template-rows" -> CssGridTrackList.parse(value)?.let { applyBlock { gridTemplateRows = it } } ?: run { appliedToTyped = false }
            "grid-template-areas" -> CssGridTemplateAreas.parse(value)?.let { applyBlock { gridTemplateAreas = it } } ?: run { appliedToTyped = false }
            "grid-area" -> CssGridArea.parse(value)?.let { applyBlock { gridArea = it } } ?: run { appliedToTyped = false }
            "grid-column" -> CssGridPlacement.parse(value)?.let { applyBlock { gridColumn = it } } ?: run { appliedToTyped = false }
            "grid-column-start" -> CssGridLine.parse(value)?.let { applyBlock { gridColumnStart = it } } ?: run { appliedToTyped = false }
            "grid-column-end" -> CssGridLine.parse(value)?.let { applyBlock { gridColumnEnd = it } } ?: run { appliedToTyped = false }
            "grid-row" -> CssGridPlacement.parse(value)?.let { applyBlock { gridRow = it } } ?: run { appliedToTyped = false }
            "grid-row-start" -> CssGridLine.parse(value)?.let { applyBlock { gridRowStart = it } } ?: run { appliedToTyped = false }
            "grid-row-end" -> CssGridLine.parse(value)?.let { applyBlock { gridRowEnd = it } } ?: run { appliedToTyped = false }
            "grid-auto-flow" -> CssGridAutoFlow.fromCss(value)?.let { applyBlock { gridAutoFlow = it } } ?: run { appliedToTyped = false }
            "grid-auto-rows" -> CssGridTrackList.parse(value)?.let { applyBlock { gridAutoRows = it } } ?: run { appliedToTyped = false }
            "grid-auto-columns" -> CssGridTrackList.parse(value)?.let { applyBlock { gridAutoColumns = it } } ?: run { appliedToTyped = false }
            "justify-items" -> CssJustifyItems.fromCss(value)?.let { applyBlock { justifyItems = it } } ?: run { appliedToTyped = false }
            "justify-self" -> CssJustifySelf.fromCss(value)?.let { applyBlock { justifySelf = it } } ?: run { appliedToTyped = false }
            "overflow-x" -> OverflowBehavior.fromCss(value)?.let { applyBlock { overflowX = it } } ?: run { appliedToTyped = false }
            "overflow-y" -> OverflowBehavior.fromCss(value)?.let { applyBlock { overflowY = it } } ?: run { appliedToTyped = false }
            "cursor" -> parseCursorValue(value)?.let { applyBlock { cursor = it } } ?: run { appliedToTyped = false }
            "pointer-events" -> CssPointerEvents.fromCss(value)?.let { applyBlock { pointerEvents = it } } ?: run { appliedToTyped = false }
            "user-select" -> CssUserSelect.fromCss(value)?.let { applyBlock { userSelect = it } } ?: run { appliedToTyped = false }
            "object-fit" -> parseObjectFit(value)?.let { applyBlock { objectFit = it } } ?: run { appliedToTyped = false }
            "aspect-ratio" -> CssAspectRatio.parse(value)?.let { applyBlock { aspectRatio = it } } ?: run { appliedToTyped = false }
            "z-index" -> {
                if (value.equals("auto", ignoreCase = true)) {
                    applyBlock { zIndex = null }
                } else {
                    value.toIntOrNull()?.let { applyBlock { zIndex = it } } ?: run { appliedToTyped = false }
                }
            }
            "transform" -> CssTransform.parse(value)?.let { applyBlock { transform = it } } ?: run { appliedToTyped = false }
            "transform-origin" -> CssBackgroundPosition.parse(value)?.let { applyBlock { transformOrigin = it } } ?: run { appliedToTyped = false }
            "transition" -> {
                val specs = CssTransitionSpec.parseList(value)
                if (specs.isNotEmpty() || value.equals("none", ignoreCase = true)) {
                    applyBlock {
                        transitions = specs
                        if (specs.isNotEmpty()) {
                            transitionProperties = specs.map { it.property }
                            transitionDurations = specs.map { it.duration }
                            transitionTimingFunctions = specs.map { it.timingFunction }
                            transitionDelays = specs.map { it.delay }
                        } else {
                            transitionProperties = listOf(CssTransitionProperty.None)
                        }
                    }
                } else {
                    appliedToTyped = false
                }
            }
            "transition-property" -> {
                val list = splitTopLevelCommas(value).mapNotNull { CssTransitionProperty.parse(it) }
                if (list.isNotEmpty()) applyBlock { transitionProperties = list } else appliedToTyped = false
            }
            "transition-duration" -> {
                val list = splitTopLevelCommas(value).mapNotNull { CssLength.parseTime(it) ?: CssLength.parse(it) }
                if (list.isNotEmpty()) applyBlock { transitionDurations = list } else appliedToTyped = false
            }
            "transition-timing-function" -> {
                val list = splitTopLevelCommas(value).map { CssTimingFunction.parse(it) }
                if (list.isNotEmpty()) applyBlock { transitionTimingFunctions = list } else appliedToTyped = false
            }
            "transition-delay" -> {
                val list = splitTopLevelCommas(value).mapNotNull { CssLength.parseTime(it) ?: CssLength.parse(it) }
                if (list.isNotEmpty()) applyBlock { transitionDelays = list } else appliedToTyped = false
            }
            "animation" -> {
                val specs = CssAnimationSpec.parseList(value)
                if (specs.isNotEmpty() || value.equals("none", ignoreCase = true)) {
                    applyBlock {
                        animations = specs
                        if (specs.isNotEmpty()) {
                            animationNames = specs.map { it.name }
                            animationDurations = specs.map { it.duration }
                            animationTimingFunctions = specs.map { it.timingFunction }
                            animationDelays = specs.map { it.delay }
                            animationIterationCounts = specs.map { it.iterationCount }
                            animationDirections = specs.map { it.direction }
                            animationFillModes = specs.map { it.fillMode }
                            animationPlayStates = specs.map { it.playState }
                        } else {
                            animationNames = listOf("none")
                        }
                    }
                } else {
                    appliedToTyped = false
                }
            }
            "animation-name" -> {
                val list = splitTopLevelCommas(value).map { it.trim().trim('"', '\'') }.filter { it.isNotEmpty() }
                if (list.isNotEmpty()) applyBlock { animationNames = list } else appliedToTyped = false
            }
            "animation-duration" -> {
                val list = splitTopLevelCommas(value).mapNotNull { CssLength.parseTime(it) ?: CssLength.parse(it) }
                if (list.isNotEmpty()) applyBlock { animationDurations = list } else appliedToTyped = false
            }
            "animation-timing-function" -> {
                val list = splitTopLevelCommas(value).map { CssTimingFunction.parse(it) }
                if (list.isNotEmpty()) applyBlock { animationTimingFunctions = list } else appliedToTyped = false
            }
            "animation-delay" -> {
                val list = splitTopLevelCommas(value).mapNotNull { CssLength.parseTime(it) ?: CssLength.parse(it) }
                if (list.isNotEmpty()) applyBlock { animationDelays = list } else appliedToTyped = false
            }
            "animation-iteration-count" -> {
                val list = splitTopLevelCommas(value).mapNotNull { CssIterationCount.parse(it) }
                if (list.isNotEmpty()) applyBlock { animationIterationCounts = list } else appliedToTyped = false
            }
            "animation-direction" -> {
                val list = splitTopLevelCommas(value).mapNotNull { CssAnimationDirection.fromCss(it) }
                if (list.isNotEmpty()) applyBlock { animationDirections = list } else appliedToTyped = false
            }
            "animation-fill-mode" -> {
                val list = splitTopLevelCommas(value).mapNotNull { CssAnimationFillMode.fromCss(it) }
                if (list.isNotEmpty()) applyBlock { animationFillModes = list } else appliedToTyped = false
            }
            "animation-play-state" -> {
                val list = splitTopLevelCommas(value).mapNotNull { CssAnimationPlayState.fromCss(it) }
                if (list.isNotEmpty()) applyBlock { animationPlayStates = list } else appliedToTyped = false
            }
            "filter" -> CssFilter.parse(value)?.let { applyBlock { filter = it } } ?: run { appliedToTyped = false }
            "backdrop-filter", "-webkit-backdrop-filter" -> CssFilter.parse(value)?.let { applyBlock { backdropFilter = it } } ?: run { appliedToTyped = false }
            "list-style-type" -> parseListStyleType(value)?.let { applyBlock { listStyleType = it } } ?: run { appliedToTyped = false }
            "fill", "stroke" -> {
                val lowerSvgPaint = value.lowercase()
                if (lowerSvgPaint != "none" && lowerSvgPaint != "currentcolor" && !lowerSvgPaint.startsWith("url(")) {
                    val col = parseCssColor(value)
                    if (col != null) {
                        recordExtra(name, formatRgbaCss(col))
                    } else {
                        appliedToTyped = false
                    }
                } else {
                    appliedToTyped = false
                }
            }
            "content" -> {
                val (parsedContent, normalizedExtra) = parseCssContentExpression(value)
                if (parsedContent != null) {
                    applyBlock { content = parsedContent }
                } else {
                    appliedToTyped = false
                }
                recordExtra("content", normalizedExtra)
            }
            "mask" -> {
                recordExtra("mask", value)
                val extractedMaskImg = extractMaskImageFromShorthand(value)
                if (extractedMaskImg != null) {
                    recordExtra("mask-image", extractedMaskImg)
                }
                appliedToTyped = true
            }
            "mask-image", "-webkit-mask-image" -> {
                recordExtra(name, value)
                appliedToTyped = true
            }
            "border-collapse" -> CssBorderCollapse.fromCss(value)?.let { applyBlock { borderCollapse = it } } ?: run { appliedToTyped = false }
            "border-spacing" -> parseLengthValue(value)?.let { applyBlock { borderSpacing = it } } ?: run { appliedToTyped = false }
            else -> appliedToTyped = false
        }

        if (!appliedToTyped) {
            recordExtra(name, value)
        }
    }

    private fun tryApplyShorthand(
        targetStyle: ComponentStyle,
        recordExtra: (String, String) -> Unit,
        name: String,
        value: String,
        important: Boolean
    ): Boolean {
        fun applyBlock(block: ComponentStyle.() -> Unit) {
            if (important) targetStyle.important(block) else targetStyle.update(block)
        }

        return when (name) {
            "margin" -> {
                val edges = CssEdgeLengths.parse(value) ?: return false
                applyBlock {
                    margin = edges
                    marginTop = edges.top
                    marginRight = edges.right
                    marginBottom = edges.bottom
                    marginLeft = edges.left
                }
                true
            }
            "padding" -> {
                val edges = CssEdgeLengths.parse(value) ?: return false
                applyBlock {
                    padding = edges
                    paddingTop = edges.top
                    paddingRight = edges.right
                    paddingBottom = edges.bottom
                    paddingLeft = edges.left
                }
                true
            }
            "gap" -> {
                val tokens = splitWhitespacePreservingParens(value)
                val rowLen = tokens.getOrNull(0)?.let(::parseLengthValue) ?: return false
                val colLen = tokens.getOrNull(1)?.let(::parseLengthValue) ?: rowLen
                applyBlock {
                    gap = rowLen
                    rowGap = rowLen
                    columnGap = colLen
                }
                true
            }
            "overflow" -> {
                val tokens = splitWhitespacePreservingParens(value)
                val ox = tokens.getOrNull(0)?.let { OverflowBehavior.fromCss(it) } ?: return false
                val oy = tokens.getOrNull(1)?.let { OverflowBehavior.fromCss(it) } ?: ox
                applyBlock {
                    overflow = ox
                    overflowX = ox
                    overflowY = oy
                }
                true
            }
            "flex" -> {
                val lower = value.lowercase()
                when (lower) {
                    "none" -> applyBlock {
                        flexGrow = 0f
                        flexShrink = 0f
                        flexBasis = CssLength.AUTO
                    }
                    "auto" -> applyBlock {
                        flexGrow = 1f
                        flexShrink = 1f
                        flexBasis = CssLength.AUTO
                    }
                    else -> {
                        val tokens = splitWhitespacePreservingParens(value)
                        when (tokens.size) {
                            1 -> {
                                val num = tokens[0].toFloatOrNull()
                                if (num != null) {
                                    applyBlock {
                                        flexGrow = num
                                        flexShrink = 1f
                                        flexBasis = CssLength.ZERO
                                    }
                                } else {
                                    val basis = parseLengthValue(tokens[0]) ?: return false
                                    applyBlock {
                                        flexGrow = 1f
                                        flexShrink = 1f
                                        flexBasis = basis
                                    }
                                }
                            }
                            2 -> {
                                val grow = tokens[0].toFloatOrNull() ?: return false
                                val shrink = tokens[1].toFloatOrNull()
                                if (shrink != null) {
                                    applyBlock {
                                        flexGrow = grow
                                        flexShrink = shrink
                                        flexBasis = CssLength.ZERO
                                    }
                                } else {
                                    val basis = parseLengthValue(tokens[1]) ?: return false
                                    applyBlock {
                                        flexGrow = grow
                                        flexShrink = 1f
                                        flexBasis = basis
                                    }
                                }
                            }
                            3 -> {
                                val grow = tokens[0].toFloatOrNull() ?: return false
                                val shrink = tokens[1].toFloatOrNull() ?: return false
                                val basis = parseLengthValue(tokens[2]) ?: return false
                                applyBlock {
                                    flexGrow = grow
                                    flexShrink = shrink
                                    flexBasis = basis
                                }
                            }
                            else -> return false
                        }
                    }
                }
                true
            }
            "border" -> {
                val (w, st, col) = parseBorderTriple(value)
                applyBlock {
                    if (w != null) {
                        borderWidth = CssEdgeLengths.all(w)
                        borderTopWidth = w
                        borderRightWidth = w
                        borderBottomWidth = w
                        borderLeftWidth = w
                    }
                    if (st != null) {
                        borderStyle = st
                        borderTopStyle = st
                        borderRightStyle = st
                        borderBottomStyle = st
                        borderLeftStyle = st
                    }
                    if (col != null) {
                        borderColor = col
                        borderTopColor = col
                        borderRightColor = col
                        borderBottomColor = col
                        borderLeftColor = col
                    }
                }
                w != null || st != null || col != null
            }
            "border-top" -> {
                val (w, st, col) = parseBorderTriple(value)
                applyBlock {
                    w?.let { borderTopWidth = it }
                    st?.let { borderTopStyle = it }
                    col?.let { borderTopColor = it }
                }
                w != null || st != null || col != null
            }
            "border-right" -> {
                val (w, st, col) = parseBorderTriple(value)
                applyBlock {
                    w?.let { borderRightWidth = it }
                    st?.let { borderRightStyle = it }
                    col?.let { borderRightColor = it }
                }
                w != null || st != null || col != null
            }
            "border-bottom" -> {
                val (w, st, col) = parseBorderTriple(value)
                applyBlock {
                    w?.let { borderBottomWidth = it }
                    st?.let { borderBottomStyle = it }
                    col?.let { borderBottomColor = it }
                }
                w != null || st != null || col != null
            }
            "border-left" -> {
                val (w, st, col) = parseBorderTriple(value)
                applyBlock {
                    w?.let { borderLeftWidth = it }
                    st?.let { borderLeftStyle = it }
                    col?.let { borderLeftColor = it }
                }
                w != null || st != null || col != null
            }
            "outline" -> {
                val (w, st, col) = parseBorderTriple(value)
                applyBlock {
                    w?.let { outlineWidth = it }
                    st?.let { outlineStyle = it }
                    col?.let { outlineColor = it }
                }
                w != null || st != null || col != null
            }
            "background" -> {
                val lower = value.lowercase()
                if (lower == "none" || lower == "transparent") {
                    applyBlock {
                        backgroundColor = RgbaColor.TRANSPARENT
                        backgroundImage = CssBackgroundImage.NONE
                    }
                    return true
                }
                var parsedAny = false
                val bgCommaLayers = splitTopLevelCommas(value)
                val parsedLayerImages = ArrayList<CssBackgroundImage>(bgCommaLayers.size)
                for (layerText in bgCommaLayers) {
                    val tokens = splitWhitespacePreservingParens(layerText)
                    var layerImg: CssBackgroundImage? = null
                    var slashPrevIsPos = false
                    for (tok in tokens) {
                        if (layerImg == null) {
                            val candidateImg = parseSingleBackgroundImageLayer(tok)
                            if (candidateImg != null) {
                                layerImg = candidateImg
                                parsedAny = true
                                slashPrevIsPos = false
                                continue
                            }
                        }
                        val col = parseCssColor(tok)
                        if (col != null) {
                            applyBlock { backgroundColor = col }
                            parsedAny = true
                            slashPrevIsPos = false
                            continue
                        }
                        val rep = CssBackgroundRepeat.fromCss(tok)
                        if (rep != null) {
                            applyBlock { backgroundRepeat = rep }
                            parsedAny = true
                            slashPrevIsPos = false
                            continue
                        }
                        val att = CssBackgroundAttachment.fromCss(tok)
                        if (att != null) {
                            applyBlock { backgroundAttachment = att }
                            parsedAny = true
                            slashPrevIsPos = false
                            continue
                        }
                        if (tok == "/") {
                            slashPrevIsPos = true
                            continue
                        }
                        if (slashPrevIsPos) {
                            CssBackgroundSize.parse(tok)?.let {
                                applyBlock { backgroundSize = it }
                                parsedAny = true
                            }
                            slashPrevIsPos = false
                        }
                    }
                    if (layerImg != null) {
                        parsedLayerImages.add(layerImg)
                    }
                }
                if (parsedLayerImages.size == 1) {
                    applyBlock { backgroundImage = parsedLayerImages[0] }
                } else if (parsedLayerImages.size > 1) {
                    applyBlock { backgroundImage = CssBackgroundImage.layered(parsedLayerImages) }
                }
                if (!parsedAny) {
                    recordExtra("background", value)
                }
                true
            }
            "place-items" -> {
                val tokens = splitWhitespacePreservingParens(value)
                val ai = tokens.getOrNull(0)?.let(::parseAlignItems)
                val ji = (tokens.getOrNull(1) ?: tokens.getOrNull(0))?.let { CssJustifyItems.fromCss(it) }
                applyBlock {
                    ai?.let { alignItems = it }
                    ji?.let { justifyItems = it }
                }
                ai != null || ji != null
            }
            "place-self" -> {
                val tokens = splitWhitespacePreservingParens(value)
                val al = tokens.getOrNull(0)?.let(::parseAlignSelf)
                val js = (tokens.getOrNull(1) ?: tokens.getOrNull(0))?.let { CssJustifySelf.fromCss(it) }
                applyBlock {
                    al?.let { alignSelf = it }
                    js?.let { justifySelf = it }
                }
                al != null || js != null
            }
            "place-content" -> {
                val tokens = splitWhitespacePreservingParens(value)
                val ac = tokens.getOrNull(0)?.let { CssAlignContent.fromCss(it) }
                val jc = (tokens.getOrNull(1) ?: tokens.getOrNull(0))?.let(::parseJustifyContent)
                applyBlock {
                    ac?.let { alignContent = it }
                    jc?.let { justifyContent = it }
                }
                ac != null || jc != null
            }
            "list-style" -> {
                val tokens = splitWhitespacePreservingParens(value)
                var matchedType: CssListStyleType? = null
                var matchedPos: String? = null
                var hasUrlImage = false
                for (tok in tokens) {
                    val lt = tok.lowercase()
                    if (lt == "inside" || lt == "outside") {
                        matchedPos = lt
                        continue
                    }
                    if (lt.startsWith("url(")) {
                        hasUrlImage = true
                        continue
                    }
                    if (matchedType == null) {
                        matchedType = parseListStyleType(lt)
                    }
                }
                if (matchedType != null) {
                    applyBlock { listStyleType = matchedType }
                }
                if (matchedPos != null) {
                    recordExtra("list-style-position", matchedPos)
                }
                if (hasUrlImage) {
                    recordExtra("list-style", value)
                }
                matchedType != null || matchedPos != null || hasUrlImage
            }
            "inset" -> {
                val edges = CssEdgeLengths.parse(value) ?: return false
                applyBlock {
                    top = edges.top
                    right = edges.right
                    bottom = edges.bottom
                    left = edges.left
                }
                true
            }
            "inset-inline" -> {
                val toks = splitWhitespacePreservingParens(value)
                val startLen = toks.getOrNull(0)?.let(::parseLengthValue) ?: return false
                val endLen = toks.getOrNull(1)?.let(::parseLengthValue) ?: startLen
                applyBlock {
                    left = startLen
                    right = endLen
                }
                true
            }
            "inset-inline-start" -> parseLengthValue(value)?.let { len -> applyBlock { left = len }; true } ?: false
            "inset-inline-end" -> parseLengthValue(value)?.let { len -> applyBlock { right = len }; true } ?: false
            "inset-block" -> {
                val toks = splitWhitespacePreservingParens(value)
                val startLen = toks.getOrNull(0)?.let(::parseLengthValue) ?: return false
                val endLen = toks.getOrNull(1)?.let(::parseLengthValue) ?: startLen
                applyBlock {
                    top = startLen
                    bottom = endLen
                }
                true
            }
            "inset-block-start" -> parseLengthValue(value)?.let { len -> applyBlock { top = len }; true } ?: false
            "inset-block-end" -> parseLengthValue(value)?.let { len -> applyBlock { bottom = len }; true } ?: false
            "margin-inline" -> {
                val toks = splitWhitespacePreservingParens(value)
                val sLen = toks.getOrNull(0)?.let(::parseLengthValue) ?: return false
                val eLen = toks.getOrNull(1)?.let(::parseLengthValue) ?: sLen
                applyBlock {
                    marginLeft = sLen
                    marginRight = eLen
                }
                true
            }
            "margin-inline-start" -> parseLengthValue(value)?.let { len -> applyBlock { marginLeft = len }; true } ?: false
            "margin-inline-end" -> parseLengthValue(value)?.let { len -> applyBlock { marginRight = len }; true } ?: false
            "margin-block" -> {
                val toks = splitWhitespacePreservingParens(value)
                val sLen = toks.getOrNull(0)?.let(::parseLengthValue) ?: return false
                val eLen = toks.getOrNull(1)?.let(::parseLengthValue) ?: sLen
                applyBlock {
                    marginTop = sLen
                    marginBottom = eLen
                }
                true
            }
            "margin-block-start" -> parseLengthValue(value)?.let { len -> applyBlock { marginTop = len }; true } ?: false
            "margin-block-end" -> parseLengthValue(value)?.let { len -> applyBlock { marginBottom = len }; true } ?: false
            "padding-inline" -> {
                val toks = splitWhitespacePreservingParens(value)
                val sLen = toks.getOrNull(0)?.let(::parseLengthValue) ?: return false
                val eLen = toks.getOrNull(1)?.let(::parseLengthValue) ?: sLen
                applyBlock {
                    paddingLeft = sLen
                    paddingRight = eLen
                }
                true
            }
            "padding-inline-start" -> parseLengthValue(value)?.let { len -> applyBlock { paddingLeft = len }; true } ?: false
            "padding-inline-end" -> parseLengthValue(value)?.let { len -> applyBlock { paddingRight = len }; true } ?: false
            "padding-block" -> {
                val toks = splitWhitespacePreservingParens(value)
                val sLen = toks.getOrNull(0)?.let(::parseLengthValue) ?: return false
                val eLen = toks.getOrNull(1)?.let(::parseLengthValue) ?: sLen
                applyBlock {
                    paddingTop = sLen
                    paddingBottom = eLen
                }
                true
            }
            "padding-block-start" -> parseLengthValue(value)?.let { len -> applyBlock { paddingTop = len }; true } ?: false
            "padding-block-end" -> parseLengthValue(value)?.let { len -> applyBlock { paddingBottom = len }; true } ?: false
            "border-inline-start" -> {
                val (w, st, col) = parseBorderTriple(value)
                applyBlock { w?.let { borderLeftWidth = it }; st?.let { borderLeftStyle = it }; col?.let { borderLeftColor = it } }
                w != null || st != null || col != null
            }
            "border-inline-end" -> {
                val (w, st, col) = parseBorderTriple(value)
                applyBlock { w?.let { borderRightWidth = it }; st?.let { borderRightStyle = it }; col?.let { borderRightColor = it } }
                w != null || st != null || col != null
            }
            "border-block-start" -> {
                val (w, st, col) = parseBorderTriple(value)
                applyBlock { w?.let { borderTopWidth = it }; st?.let { borderTopStyle = it }; col?.let { borderTopColor = it } }
                w != null || st != null || col != null
            }
            "border-block-end" -> {
                val (w, st, col) = parseBorderTriple(value)
                applyBlock { w?.let { borderBottomWidth = it }; st?.let { borderBottomStyle = it }; col?.let { borderBottomColor = it } }
                w != null || st != null || col != null
            }
            "border-inline" -> {
                val (w, st, col) = parseBorderTriple(value)
                applyBlock {
                    w?.let { borderLeftWidth = it; borderRightWidth = it }
                    st?.let { borderLeftStyle = it; borderRightStyle = it }
                    col?.let { borderLeftColor = it; borderRightColor = it }
                }
                w != null || st != null || col != null
            }
            "border-block" -> {
                val (w, st, col) = parseBorderTriple(value)
                applyBlock {
                    w?.let { borderTopWidth = it; borderBottomWidth = it }
                    st?.let { borderTopStyle = it; borderBottomStyle = it }
                    col?.let { borderTopColor = it; borderBottomColor = it }
                }
                w != null || st != null || col != null
            }
            "font" -> applyFontShorthand(value, ::applyBlock)
            else -> false
        }
    }

    private fun parseBorderTriple(value: String): Triple<CssLength?, CssBorderStyle?, RgbaColor?> {
        val lower = value.trim().lowercase()
        if (lower == "none" || lower == "0") {
            return Triple(CssLength.ZERO, CssBorderStyle.NONE, null)
        }
        var width: CssLength? = null
        var style: CssBorderStyle? = null
        var color: RgbaColor? = null
        for (tok in splitWhitespacePreservingParens(value)) {
            if (style == null) {
                val st = CssBorderStyle.fromCss(tok)
                if (st != null) {
                    style = st
                    continue
                }
            }
            if (color == null) {
                val col = parseCssColor(tok)
                if (col != null) {
                    color = col
                    continue
                }
            }
            if (width == null) {
                val len = parseBorderWidthLength(tok)
                if (len != null) {
                    width = len
                }
            }
        }
        return Triple(width, style, color)
    }

    private fun parseBorderWidthLength(value: String): CssLength? {
        return when (value.trim().lowercase()) {
            "thin" -> CssLength(1f, CssUnit.PX)
            "medium" -> CssLength(3f, CssUnit.PX)
            "thick" -> CssLength(5f, CssUnit.PX)
            else -> parseLengthValue(value)
        }
    }

    private fun parseFontSizeLength(value: String): CssLength? {
        return when (value.trim().lowercase()) {
            "xx-small" -> CssLength(9f, CssUnit.PX)
            "x-small" -> CssLength(10f, CssUnit.PX)
            "small" -> CssLength(13f, CssUnit.PX)
            "medium" -> CssLength(16f, CssUnit.PX)
            "large" -> CssLength(18f, CssUnit.PX)
            "x-large" -> CssLength(24f, CssUnit.PX)
            "xx-large" -> CssLength(32f, CssUnit.PX)
            "smaller" -> CssLength(83.333f, CssUnit.PERCENT)
            "larger" -> CssLength(120f, CssUnit.PERCENT)
            else -> parseLengthValue(value)
        }
    }

    private fun parseLengthValue(value: String): CssLength? {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        return when (lower) {
            "auto" -> CssLength.AUTO
            "none" -> CssLength.NONE
            "normal" -> CssLength.NORMAL
            "min-content" -> CssLength.MIN_CONTENT
            "max-content" -> CssLength.MAX_CONTENT
            "fit-content" -> CssLength.FIT_CONTENT
            else -> CssLength.parse(trimmed)
        }
    }

    private fun parseOpacityFloat(value: String): Float? {
        val t = value.trim()
        val tl = t.lowercase()
        if (tl.startsWith("calc(") || tl.startsWith("min(") || tl.startsWith("max(") || tl.startsWith("clamp(")) {
            return WebCssMathEvaluator.evaluateLengthPx(t, percentBasePx = 1f)?.coerceIn(0f, 1f)
        }
        return if (t.endsWith("%")) {
            t.dropLast(1).toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f)
        } else {
            t.toFloatOrNull()?.coerceIn(0f, 1f)
        }
    }

    internal fun stripContentAltText(rawValue: String): String {
        val len = rawValue.length
        var inSingle = false
        var inDouble = false
        var paren = 0
        var i = 0
        while (i < len) {
            val ch = rawValue[i]
            when {
                ch == '\\' -> i += if (i + 1 < len) 2 else 1
                ch == '\'' && !inDouble -> { inSingle = !inSingle; i++ }
                ch == '"' && !inSingle -> { inDouble = !inDouble; i++ }
                !inSingle && !inDouble && ch == '(' -> { paren++; i++ }
                !inSingle && !inDouble && ch == ')' -> { if (paren > 0) paren--; i++ }
                !inSingle && !inDouble && paren == 0 && ch == '/' -> {
                    return rawValue.substring(0, i).trim()
                }
                else -> i++
            }
        }
        return rawValue.trim()
    }

    internal fun decodeCssStringEscapes(rawText: String): String {
        if ('\\' !in rawText) return rawText
        val sb = StringBuilder(rawText.length)
        val len = rawText.length
        var i = 0
        while (i < len) {
            val ch = rawText[i]
            if (ch != '\\') {
                sb.append(ch)
                i++
                continue
            }
            if (i + 1 >= len) {
                sb.append('\uFFFD')
                i++
                continue
            }
            val next = rawText[i + 1]
            if (next == '\n' || next == '\u000C') {
                i += 2
                continue
            }
            if (next == '\r') {
                i += if (i + 2 < len && rawText[i + 2] == '\n') 3 else 2
                continue
            }
            if (isCssHexDigit(next)) {
                var hexEnd = i + 1
                while (hexEnd < len && hexEnd - (i + 1) < 6 && isCssHexDigit(rawText[hexEnd])) {
                    hexEnd++
                }
                val codePoint = rawText.substring(i + 1, hexEnd).toIntOrNull(16) ?: 0xFFFD
                // CSS Syntax L3 §4.3.7: consume a single trailing whitespace character after hex escape
                var nextIdx = hexEnd
                if (nextIdx < len) {
                    val ws = rawText[nextIdx]
                    if (ws == ' ' || ws == '\t' || ws == '\n' || ws == '\u000C') {
                        nextIdx++
                    } else if (ws == '\r') {
                        nextIdx += if (nextIdx + 1 < len && rawText[nextIdx + 1] == '\n') 2 else 1
                    }
                }
                appendCssCodePoint(sb, codePoint)
                i = nextIdx
                continue
            }
            sb.append(next)
            i += 2
        }
        return sb.toString()
    }

    private fun isCssHexDigit(ch: Char): Boolean =
        ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'

    private fun appendCssCodePoint(sb: StringBuilder, codePoint: Int) {
        if (codePoint <= 0 || codePoint > 0x10FFFF || codePoint in 0xD800..0xDFFF) {
            sb.append('\uFFFD')
        } else if (codePoint <= 0xFFFF) {
            sb.append(codePoint.toChar())
        } else {
            val cp = codePoint - 0x10000
            sb.append((0xD800 + (cp ushr 10)).toChar())
            sb.append((0xDC00 + (cp and 0x3FF)).toChar())
        }
    }

    private fun formatCssQuotedString(text: String): String = buildString(text.length + 2) {
        append('"')
        for (ch in text) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\a ")
                '\r' -> append("\\d ")
                else -> append(ch)
            }
        }
        append('"')
    }

    private sealed interface ContentItem {
        data class Text(val text: String) : ContentItem
        data class Attr(val attrName: String) : ContentItem
        data class Raw(val token: String) : ContentItem
    }

    internal fun parseCssContentExpression(
        rawValue: String,
        attrResolver: ((String) -> String)? = null
    ): Pair<CssContentValue?, String> {
        val stripped = stripContentAltText(rawValue)
        if (stripped.isEmpty()) return null to ""
        val lower = stripped.lowercase()
        if (lower == "none") return CssContentValue.None to "none"
        if (lower == "normal") return CssContentValue.Normal to "normal"

        val items = ArrayList<ContentItem>()
        val len = stripped.length
        var i = 0
        while (i < len) {
            while (i < len && stripped[i].isWhitespace()) i++
            if (i >= len) break
            val ch = stripped[i]
            if (ch == '"' || ch == '\'') {
                val quote = ch
                var j = i + 1
                while (j < len) {
                    val c = stripped[j]
                    if (c == '\\') {
                        j += if (j + 1 < len) 2 else 1
                        continue
                    }
                    if (c == quote) break
                    j++
                }
                val rawInner = stripped.substring(i + 1, j.coerceAtMost(len))
                items.add(ContentItem.Text(decodeCssStringEscapes(rawInner)))
                i = if (j < len) j + 1 else len
                continue
            }
            if (stripped.regionMatches(i, "attr(", 0, 5, ignoreCase = true)) {
                val close = findMatchingParen(stripped, i + 4)
                if (close != -1) {
                    val attrInner = stripped.substring(i + 5, close).trim()
                    val attrName = attrInner.substringBefore(',').trim().split(Regex("""\s+""")).firstOrNull()
                        ?.removeSurrounding("\"")?.removeSurrounding("'").orEmpty()
                    if (attrName.isNotEmpty()) {
                        if (attrResolver != null) {
                            items.add(ContentItem.Text(attrResolver(attrName)))
                        } else {
                            items.add(ContentItem.Attr(attrName))
                        }
                    }
                    i = close + 1
                    continue
                }
            }
            var j = i
            var paren = 0
            var inS = false
            var inD = false
            while (j < len) {
                val c = stripped[j]
                when {
                    c == '\\' -> j += if (j + 1 < len) 2 else 1
                    c == '\'' && !inD -> { inS = !inS; j++ }
                    c == '"' && !inS -> { inD = !inD; j++ }
                    !inS && !inD && c == '(' -> { paren++; j++ }
                    !inS && !inD && c == ')' -> { if (paren > 0) paren--; j++ }
                    !inS && !inD && paren == 0 && (c.isWhitespace() || c == '"' || c == '\'') -> break
                    else -> j++
                }
            }
            val tok = stripped.substring(i, j).trim()
            if (tok.isNotEmpty()) {
                items.add(ContentItem.Raw(tok))
            }
            i = j
        }

        if (items.isEmpty()) return null to stripped
        if (items.size == 1) {
            when (val only = items[0]) {
                is ContentItem.Attr -> return CssContentValue.Attr(only.attrName) to stripped
                is ContentItem.Raw -> return CssContentValue.parse(only.token) to stripped
                is ContentItem.Text -> return CssContentValue.Text(only.text) to formatCssQuotedString(only.text)
            }
        }
        if (items.all { it is ContentItem.Text }) {
            val combined = buildString {
                for (item in items) append((item as ContentItem.Text).text)
            }
            return CssContentValue.Text(combined) to formatCssQuotedString(combined)
        }
        return null to stripped
    }

    private fun extractMaskImageFromShorthand(value: String): String? {
        val layers = splitTopLevelCommas(value)
        if (layers.isEmpty()) return null
        val extracted = ArrayList<String>(layers.size)
        for (layer in layers) {
            val toks = splitWhitespacePreservingParens(layer)
            val urlTok = toks.firstOrNull {
                val lt = it.lowercase()
                lt.startsWith("url(") || lt.startsWith("linear-gradient(") ||
                    lt.startsWith("radial-gradient(") || lt.startsWith("repeating-linear-gradient(") ||
                    lt.startsWith("repeating-radial-gradient(") || lt.startsWith("conic-gradient(")
            }
            if (urlTok != null) {
                extracted.add(urlTok)
            } else if (toks.any { it.equals("none", ignoreCase = true) }) {
                extracted.add("none")
            }
        }
        return extracted.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    private fun parseBackgroundImageValue(value: String): CssBackgroundImage? {
        val trimmed = value.trim()
        if (trimmed.equals("none", ignoreCase = true)) return CssBackgroundImage.NONE
        val layers = splitTopLevelCommas(trimmed)
        if (layers.isEmpty()) return null
        if (layers.size == 1) {
            return parseSingleBackgroundImageLayer(layers[0])
        }
        val parsedLayers = ArrayList<CssBackgroundImage>(layers.size)
        for (layer in layers) {
            val parsed = parseSingleBackgroundImageLayer(layer) ?: return null
            parsedLayers.add(parsed)
        }
        return CssBackgroundImage.layered(parsedLayers)
    }

    private fun parseSingleBackgroundImageLayer(rawLayer: String): CssBackgroundImage? {
        val trimmed = rawLayer.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.equals("none", ignoreCase = true)) return CssBackgroundImage.NONE
        val lower = trimmed.lowercase()
        if (lower.startsWith("linear-gradient(") ||
            lower.startsWith("repeating-linear-gradient(") ||
            lower.startsWith("radial-gradient(") ||
            lower.startsWith("repeating-radial-gradient(")
        ) {
            parseCssGradient(trimmed)?.let { return CssBackgroundImage.fromGradient(it) }
        }
        return CssBackgroundImage.parse(trimmed)
    }

    private fun parseCssGradient(rawToken: String): Gradient? {
        val trimmed = rawToken.trim()
        val open = trimmed.indexOf('(')
        val close = trimmed.lastIndexOf(')')
        if (open <= 0 || close <= open) return null
        val fnName = trimmed.substring(0, open).trim().lowercase()
        val inner = trimmed.substring(open + 1, close).trim()
        val args = splitTopLevelCommas(inner)
        if (args.isEmpty()) return null

        return when (fnName) {
            "linear-gradient", "repeating-linear-gradient" -> {
                val repeating = fnName.startsWith("repeating-")
                val firstArg = args[0].trim()
                val dirAngle = parseLinearDirectionOrAngle(firstArg)
                val stopArgs = if (dirAngle != null) args.drop(1) else args
                val stops = parseGradientStopsWithCssColors(stopArgs)
                if (stops.isEmpty()) null else LinearGradient(
                    angleDegrees = dirAngle ?: 180f,
                    stops = stops,
                    repeating = repeating
                )
            }
            "radial-gradient", "repeating-radial-gradient" -> {
                val repeating = fnName.startsWith("repeating-")
                val firstArg = args[0].trim()
                val radialSpec = parseRadialHeaderSpec(firstArg)
                val stopArgs = if (radialSpec != null) args.drop(1) else args
                val stops = parseGradientStopsWithCssColors(stopArgs)
                if (stops.isEmpty()) null else RadialGradient(
                    centerX = radialSpec?.centerX ?: 0.5f,
                    centerY = radialSpec?.centerY ?: 0.5f,
                    radiusX = radialSpec?.radiusX ?: 0.70710677f,
                    radiusY = radialSpec?.radiusY ?: 0.70710677f,
                    shape = radialSpec?.shape ?: RadialGradientShape.ELLIPSE,
                    stops = stops,
                    repeating = repeating
                )
            }
            else -> null
        }
    }

    private fun stripGradientColorInterpolation(rawArg: String): String {
        val toks = splitWhitespacePreservingParens(rawArg.trim())
        val out = ArrayList<String>(toks.size)
        var i = 0
        while (i < toks.size) {
            if (toks[i].equals("in", ignoreCase = true)) {
                i += 2
                if (i + 1 < toks.size && toks[i + 1].equals("hue", ignoreCase = true)) {
                    i += 2
                }
                continue
            }
            out.add(toks[i])
            i++
        }
        return out.joinToString(" ")
    }

    private fun parseLinearDirectionOrAngle(rawFirstArg: String): Float? {
        val cleaned = stripGradientColorInterpolation(rawFirstArg).trim().lowercase().replace(Regex("""\s+"""), " ")
        if (cleaned.isEmpty()) return null
        return when {
            cleaned.endsWith("deg") -> cleaned.dropLast(3).trim().toFloatOrNull()
            cleaned.endsWith("turn") -> cleaned.dropLast(4).trim().toFloatOrNull()?.times(360f)
            cleaned.endsWith("grad") -> cleaned.dropLast(4).trim().toFloatOrNull()?.times(0.9f)
            cleaned.endsWith("rad") -> cleaned.dropLast(3).trim().toFloatOrNull()?.times((180.0 / PI).toFloat())
            cleaned == "to top" -> 0f
            cleaned == "to top right" || cleaned == "to right top" -> 45f
            cleaned == "to right" -> 90f
            cleaned == "to bottom right" || cleaned == "to right bottom" -> 135f
            cleaned == "to bottom" -> 180f
            cleaned == "to bottom left" || cleaned == "to left bottom" -> 225f
            cleaned == "to left" -> 270f
            cleaned == "to top left" || cleaned == "to left top" -> 315f
            else -> null
        }
    }

    private data class ParsedRadialHeaderSpec(
        val centerX: Float,
        val centerY: Float,
        val radiusX: Float,
        val radiusY: Float,
        val shape: RadialGradientShape
    )

    private fun parseRadialHeaderSpec(rawFirstArg: String): ParsedRadialHeaderSpec? {
        val cleaned = stripGradientColorInterpolation(rawFirstArg).trim()
        if (cleaned.isEmpty()) return null
        if (parseCssColor(cleaned) != null) return null
        val lower = cleaned.lowercase()
        val toks = splitWhitespacePreservingParens(lower)
        if (toks.isEmpty()) return null

        val hasShapeOrExtentOrAt = toks.any {
            it == "circle" || it == "ellipse" || it == "at" ||
                it == "closest-side" || it == "farthest-side" ||
                it == "closest-corner" || it == "farthest-corner"
        }
        if (!hasShapeOrExtentOrAt) {
            // Check if tokens are purely sizes (e.g. `50% 50%`) without a color
            val firstTokIsColor = parseCssColor(toks[0]) != null
            if (firstTokIsColor || !toks.all { it.endsWith("%") || it.endsWith("px") || it.endsWith("em") || it.endsWith("rem") }) {
                return null
            }
        }

        val atIndex = toks.indexOf("at")
        val shapeAndSizeToks = if (atIndex >= 0) toks.subList(0, atIndex) else toks
        val posToks = if (atIndex >= 0 && atIndex + 1 < toks.size) toks.subList(atIndex + 1, toks.size) else emptyList()

        val (cx, cy) = parseRadialPosition(posToks)
        var shape: RadialGradientShape? = null
        var extentKeyword: String? = null
        val explicitLengths = ArrayList<String>()

        for (tok in shapeAndSizeToks) {
            when (tok) {
                "circle" -> shape = RadialGradientShape.CIRCLE
                "ellipse" -> shape = RadialGradientShape.ELLIPSE
                "closest-side", "farthest-side", "closest-corner", "farthest-corner" -> extentKeyword = tok
                else -> explicitLengths.add(tok)
            }
        }
        val finalShape = shape ?: if (explicitLengths.size == 1) RadialGradientShape.CIRCLE else RadialGradientShape.ELLIPSE

        var rx: Float
        var ry: Float
        if (explicitLengths.isNotEmpty()) {
            val l0 = parseNormalizedGradientRadius(explicitLengths[0]) ?: 0.5f
            val l1 = explicitLengths.getOrNull(1)?.let { parseNormalizedGradientRadius(it) } ?: l0
            rx = l0.coerceAtLeast(0.001f)
            ry = if (finalShape == RadialGradientShape.CIRCLE) rx else l1.coerceAtLeast(0.001f)
        } else {
            when (extentKeyword ?: "farthest-corner") {
                "closest-side" -> {
                    val dx = min(cx, 1f - cx).coerceAtLeast(0.001f)
                    val dy = min(cy, 1f - cy).coerceAtLeast(0.001f)
                    if (finalShape == RadialGradientShape.CIRCLE) {
                        val r = min(dx, dy)
                        rx = r; ry = r
                    } else {
                        rx = dx; ry = dy
                    }
                }
                "farthest-side" -> {
                    val dx = max(cx, 1f - cx).coerceAtLeast(0.001f)
                    val dy = max(cy, 1f - cy).coerceAtLeast(0.001f)
                    if (finalShape == RadialGradientShape.CIRCLE) {
                        val r = max(dx, dy)
                        rx = r; ry = r
                    } else {
                        rx = dx; ry = dy
                    }
                }
                "closest-corner" -> {
                    val dx = min(cx, 1f - cx).coerceAtLeast(0.001f)
                    val dy = min(cy, 1f - cy).coerceAtLeast(0.001f)
                    if (finalShape == RadialGradientShape.CIRCLE) {
                        val r = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(0.001f)
                        rx = r; ry = r
                    } else {
                        val root2 = sqrt(2.0).toFloat()
                        rx = (dx * root2).coerceAtLeast(0.001f)
                        ry = (dy * root2).coerceAtLeast(0.001f)
                    }
                }
                else -> {
                    // farthest-corner (W3C default)
                    val dx = max(cx, 1f - cx).coerceAtLeast(0.001f)
                    val dy = max(cy, 1f - cy).coerceAtLeast(0.001f)
                    if (finalShape == RadialGradientShape.CIRCLE) {
                        val r = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(0.001f)
                        rx = r; ry = r
                    } else {
                        val root2 = sqrt(2.0).toFloat()
                        rx = (dx * root2).coerceAtLeast(0.001f)
                        ry = (dy * root2).coerceAtLeast(0.001f)
                    }
                }
            }
        }
        return ParsedRadialHeaderSpec(cx, cy, rx, ry, finalShape)
    }

    private fun parseRadialPosition(posToks: List<String>): Pair<Float, Float> {
        if (posToks.isEmpty()) return 0.5f to 0.5f
        fun parsePosAxis(tok: String): Float = when (tok) {
            "left", "top" -> 0f
            "center" -> 0.5f
            "right", "bottom" -> 1f
            else -> parseNormalizedGradientPosition(tok) ?: 0.5f
        }
        if (posToks.size == 1) {
            val t = posToks[0]
            return when (t) {
                "top" -> 0.5f to 0f
                "bottom" -> 0.5f to 1f
                "left" -> 0f to 0.5f
                "right" -> 1f to 0.5f
                "center" -> 0.5f to 0.5f
                else -> parsePosAxis(t) to 0.5f
            }
        }
        if (posToks.size == 2) {
            val t0 = posToks[0]
            val t1 = posToks[1]
            return if ((t0 == "top" || t0 == "bottom") || (t1 == "left" || t1 == "right")) {
                parsePosAxis(t1) to parsePosAxis(t0)
            } else {
                parsePosAxis(t0) to parsePosAxis(t1)
            }
        }
        // 3 or 4 token CSS background-position e.g. `right 10% bottom 20%`
        var cx = 0.5f
        var cy = 0.5f
        var idx = 0
        while (idx < posToks.size) {
            val kw = posToks[idx]
            val next = posToks.getOrNull(idx + 1)
            val offset = next?.let { parseNormalizedGradientPosition(it) }
            when (kw) {
                "left" -> {
                    cx = offset ?: 0f
                    idx += if (offset != null) 2 else 1
                }
                "right" -> {
                    cx = if (offset != null) (1f - offset) else 1f
                    idx += if (offset != null) 2 else 1
                }
                "top" -> {
                    cy = offset ?: 0f
                    idx += if (offset != null) 2 else 1
                }
                "bottom" -> {
                    cy = if (offset != null) (1f - offset) else 1f
                    idx += if (offset != null) 2 else 1
                }
                "center" -> {
                    idx++
                }
                else -> idx++
            }
        }
        return cx.coerceIn(0f, 1f) to cy.coerceIn(0f, 1f)
    }

    private fun parseNormalizedGradientRadius(tok: String): Float? {
        val s = tok.trim().lowercase()
        return when {
            s.endsWith("%") -> s.dropLast(1).toFloatOrNull()?.div(100f)
            s.endsWith("px") -> s.dropLast(2).toFloatOrNull()?.div(200f)
            s.endsWith("rem") || s.endsWith("em") -> {
                val num = s.removeSuffix("rem").removeSuffix("em").toFloatOrNull() ?: return null
                (num * 16f) / 200f
            }
            s == "0" -> 0f
            else -> s.toFloatOrNull()
        }
    }

    private fun parseNormalizedGradientPosition(tok: String): Float? {
        val s = tok.trim().lowercase()
        if (s.startsWith("calc(") || s.startsWith("min(") || s.startsWith("max(") || s.startsWith("clamp(")) {
            return WebCssMathEvaluator.evaluateLengthPx(s, percentBasePx = 100f)?.div(100f)
        }
        return when {
            s.endsWith("%") -> s.dropLast(1).toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f)
            s.endsWith("px") -> s.dropLast(2).toFloatOrNull()?.div(200f)?.coerceIn(0f, 1f)
            s.endsWith("rem") || s.endsWith("em") -> {
                val num = s.removeSuffix("rem").removeSuffix("em").toFloatOrNull() ?: return null
                ((num * 16f) / 200f).coerceIn(0f, 1f)
            }
            s == "0" -> 0f
            else -> s.toFloatOrNull()?.coerceIn(0f, 1f)
        }
    }

    private fun parseGradientStopsWithCssColors(rawStops: List<String>): List<GradientStop> {
        val out = ArrayList<GradientStop>(rawStops.size)
        for (rawStop in rawStops) {
            val trimmed = rawStop.trim()
            if (trimmed.isEmpty()) continue
            parseCssColor(trimmed)?.let {
                out.add(GradientStop(it, null))
                continue
            }
            val toks = splitWhitespacePreservingParens(trimmed)
            if (toks.isEmpty()) continue
            var color: RgbaColor? = null
            var colorEndIdx = toks.size
            // Try matching longest prefix as color, else last tokens might be positions
            for (endIdx in toks.size downTo 1) {
                val candidate = toks.subList(0, endIdx).joinToString(" ")
                val parsed = parseCssColor(candidate)
                if (parsed != null) {
                    color = parsed
                    colorEndIdx = endIdx
                    break
                }
            }
            val resolvedColor = color ?: continue
            val posToks = toks.subList(colorEndIdx, toks.size)
            if (posToks.isEmpty()) {
                out.add(GradientStop(resolvedColor, null))
            } else {
                var addedAnyPos = false
                for (pt in posToks) {
                    val pos = parseNormalizedGradientPosition(pt)
                    if (pos != null) {
                        out.add(GradientStop(resolvedColor, pos))
                        addedAnyPos = true
                    }
                }
                if (!addedAnyPos) {
                    out.add(GradientStop(resolvedColor, null))
                }
            }
        }
        return out
    }

    private fun parseCursorValue(value: String): com.nexustools.genericui.style.css.CssCursorValue? {
        val trimmed = value.trim()
        if (trimmed.contains("url(", ignoreCase = true)) {
            return CssCustomCursor.parse(trimmed)
        }
        return CssCursor.fromCss(trimmed)
    }

    private fun parseDisplayValue(value: String): CssDisplay? {
        val lower = value.trim().lowercase()
        CssDisplay.fromCss(lower)?.let { return it }
        return when (lower) {
            "-webkit-flex", "-ms-flexbox", "-moz-box", "-webkit-box", "box" -> CssDisplay.FLEX
            "-webkit-inline-flex", "-ms-inline-flexbox", "-webkit-inline-box" -> CssDisplay.INLINE_FLEX
            "list-item", "flow-root" -> CssDisplay.BLOCK
            else -> null
        }
    }

    private fun parseTextAlignment(value: String): TextAlignment? {
        return when (value.trim().lowercase()) {
            "left", "start" -> TextAlignment.START
            "right", "end" -> TextAlignment.END
            "center" -> TextAlignment.CENTER
            "justify" -> TextAlignment.JUSTIFY
            else -> null
        }
    }

    private fun parseTextTransform(value: String): TextTransform? {
        return when (value.trim().lowercase()) {
            "none" -> TextTransform.NONE
            "lowercase" -> TextTransform.LOWERCASE
            "uppercase" -> TextTransform.UPPERCASE
            "capitalize" -> TextTransform.CAPITALIZE
            else -> null
        }
    }

    private fun parseTextOverflow(value: String): TextOverflow? {
        return when (value.trim().lowercase()) {
            "ellipsis" -> TextOverflow.ELLIPSIS
            "clip" -> TextOverflow.NOWRAP
            else -> null
        }
    }

    private fun parseFlexDirection(value: String): FlexDirection? {
        return when (value.trim().lowercase()) {
            "row" -> FlexDirection.ROW
            "row-reverse" -> FlexDirection.ROW_REVERSE
            "column" -> FlexDirection.COLUMN
            "column-reverse" -> FlexDirection.COLUMN_REVERSE
            else -> null
        }
    }

    private fun parseFlexWrap(value: String): FlexWrap? {
        return when (value.trim().lowercase()) {
            "nowrap" -> FlexWrap.NOWRAP
            "wrap" -> FlexWrap.WRAP
            "wrap-reverse" -> FlexWrap.WRAP_REVERSE
            else -> null
        }
    }

    private fun parseJustifyContent(value: String): JustifyContent? {
        return when (value.trim().lowercase()) {
            "flex-start", "start", "left" -> JustifyContent.START
            "flex-end", "end", "right" -> JustifyContent.END
            "center" -> JustifyContent.CENTER
            "space-between" -> JustifyContent.BETWEEN
            "space-around" -> JustifyContent.AROUND
            "space-evenly" -> JustifyContent.EVENLY
            else -> null
        }
    }

    private fun parseAlignItems(value: String): AlignItems? {
        return when (value.trim().lowercase()) {
            "flex-start", "start" -> AlignItems.START
            "flex-end", "end" -> AlignItems.END
            "center" -> AlignItems.CENTER
            "baseline" -> AlignItems.BASELINE
            "stretch" -> AlignItems.STRETCH
            else -> null
        }
    }

    private fun parseAlignSelf(value: String): AlignSelf? {
        return when (value.trim().lowercase()) {
            "auto" -> AlignSelf.AUTO
            "flex-start", "start" -> AlignSelf.START
            "flex-end", "end" -> AlignSelf.END
            "center" -> AlignSelf.CENTER
            "baseline" -> AlignSelf.BASELINE
            "stretch" -> AlignSelf.STRETCH
            else -> null
        }
    }

    private fun parseObjectFit(value: String): ObjectFit? {
        return when (value.trim().lowercase()) {
            "contain" -> ObjectFit.CONTAIN
            "cover" -> ObjectFit.COVER
            "fill" -> ObjectFit.FILL
            "scale-down" -> ObjectFit.SCALE_DOWN
            "none" -> ObjectFit.NONE
            else -> null
        }
    }

    private fun applyFontShorthand(
        value: String,
        applyBlock: (ComponentStyle.() -> Unit) -> Unit
    ): Boolean {
        val tokens = splitWhitespacePreservingParens(value)
        if (tokens.isEmpty()) return false
        var parsedStyle: CssFontStyle? = null
        var parsedWeight: Pair<FontWeight, Int>? = null
        var sizeIdx = -1
        for (i in tokens.indices) {
            val lower = tokens[i].lowercase()
            if (sizeIdx == -1) {
                when (lower) {
                    "italic", "oblique" -> { parsedStyle = CssFontStyle.fromCss(lower); continue }
                    "bold", "bolder", "lighter", "100", "200", "300", "400", "500", "600", "700", "800", "900" -> {
                        val num = when (lower) {
                            "bold" -> 700
                            "bolder" -> 800
                            "lighter" -> 200
                            else -> lower.toInt()
                        }
                        val fw = when {
                            num <= 250 -> FontWeight.LIGHTER
                            num <= 350 -> FontWeight.LIGHT
                            num <= 450 -> FontWeight.NORMAL
                            num <= 550 -> FontWeight.MEDIUM
                            num <= 650 -> FontWeight.SEMIBOLD
                            num <= 750 -> FontWeight.BOLD
                            else -> FontWeight.BOLDER
                        }
                        parsedWeight = fw to num
                        continue
                    }
                    "normal", "small-caps" -> continue
                }
                val sizePart = tokens[i].substringBefore('/').trim()
                if (parseFontSizeLength(sizePart) != null) {
                    sizeIdx = i
                    break
                }
            }
        }
        if (sizeIdx == -1) return false
        val sizeToken = tokens[sizeIdx]
        val sizeStr = sizeToken.substringBefore('/').trim()
        val fontSizeVal = parseFontSizeLength(sizeStr) ?: return false
        var lineHeightVal: CssLength? = null
        var familyStartIdx = sizeIdx + 1
        if ('/' in sizeToken) {
            val lhStr = sizeToken.substringAfter('/').trim()
            if (lhStr.isNotEmpty()) {
                lineHeightVal = CssLength.parseLineHeight(lhStr)
            } else if (familyStartIdx < tokens.size) {
                lineHeightVal = CssLength.parseLineHeight(tokens[familyStartIdx++])
            }
        } else if (familyStartIdx < tokens.size && tokens[familyStartIdx] == "/") {
            familyStartIdx++
            if (familyStartIdx < tokens.size) {
                lineHeightVal = CssLength.parseLineHeight(tokens[familyStartIdx++])
            }
        } else if (familyStartIdx < tokens.size && tokens[familyStartIdx].startsWith("/")) {
            lineHeightVal = CssLength.parseLineHeight(tokens[familyStartIdx++].substring(1))
        }
        val familyRaw = if (familyStartIdx < tokens.size) tokens.subList(familyStartIdx, tokens.size).joinToString(" ") else ""
        val parsedFamily = if (familyRaw.isNotEmpty()) CssFontFamily.parse(familyRaw) else null
        applyBlock {
            parsedStyle?.let { fontStyle = it }
            parsedWeight?.let { (fw, num) ->
                fontWeight = fw
                fontWeightNumeric = num
            }
            fontSize = fontSizeVal
            lineHeightVal?.let { lineHeight = it }
            parsedFamily?.let { fontFamily = it }
        }
        return true
    }

    /**
     * Parses CSS colors including hex, `rgb()`/`rgba()`, `hsl()`/`hsla()`, `oklab()`, `oklch()`,
     * `color-mix()`, `transparent`, and named colors.
     */
    fun parseCssColor(raw: String?): RgbaColor? {
        val t = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lower = t.lowercase()
        NAMED_COLORS[lower]?.let { argb ->
            return RgbaColor(
                (argb ushr 16) and 0xFF,
                (argb ushr 8) and 0xFF,
                argb and 0xFF,
                (argb ushr 24) and 0xFF
            )
        }
        RgbaColor.fromCss(t)?.let { return it }
        return when {
            lower.startsWith("rgb(") || lower.startsWith("rgba(") -> parseRgbColor(t)
            lower.startsWith("hsl(") || lower.startsWith("hsla(") -> parseHslColor(t)
            lower.startsWith("oklab(") -> parseOklabColor(t)
            lower.startsWith("oklch(") -> parseOklchColor(t)
            lower.startsWith("color-mix(") -> parseColorMix(t)
            else -> null
        }
    }

    private fun findTopLevelSlash(inner: String): Int {
        var paren = 0
        for (i in inner.indices) {
            when (inner[i]) {
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                '/' -> if (paren == 0) return i
            }
        }
        return -1
    }

    private fun splitSpaceOrCommaPreservingParens(text: String): List<String> {
        val result = ArrayList<String>()
        val cur = StringBuilder()
        var paren = 0
        for (ch in text) {
            when {
                ch == '(' -> { paren++; cur.append(ch) }
                ch == ')' -> { if (paren > 0) paren--; cur.append(ch) }
                paren == 0 && (ch.isWhitespace() || ch == ',') -> {
                    if (cur.isNotEmpty()) {
                        result.add(cur.toString())
                        cur.setLength(0)
                    }
                }
                else -> cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) result.add(cur.toString())
        return result
    }

    private fun parseRgbColor(raw: String): RgbaColor? {
        val open = raw.indexOf('(')
        val close = raw.lastIndexOf(')')
        if (open == -1 || close <= open) return null
        val inner = raw.substring(open + 1, close).trim()
        val slashIdx = findTopLevelSlash(inner)
        val mainArgs = if (slashIdx >= 0) {
            splitSpaceOrCommaPreservingParens(inner.substring(0, slashIdx)) + inner.substring(slashIdx + 1).trim()
        } else {
            splitSpaceOrCommaPreservingParens(inner)
        }
        if (mainArgs.size < 3) return null
        fun parseChan(tok: String): Int? {
            val s = tok.trim().lowercase()
            if (s == "none") return 0
            return if (s.endsWith("%")) {
                s.dropLast(1).toFloatOrNull()?.let { ((it / 100f) * 255f).roundToInt().coerceIn(0, 255) }
            } else {
                s.toFloatOrNull()?.roundToInt()?.coerceIn(0, 255)
            }
        }
        val r = parseChan(mainArgs[0]) ?: return null
        val g = parseChan(mainArgs[1]) ?: return null
        val b = parseChan(mainArgs[2]) ?: return null
        val a = if (mainArgs.size >= 4) parseAlphaFloat(mainArgs[3]) else 1f
        return RgbaColor(r, g, b, (a * 255f).roundToInt().coerceIn(0, 255))
    }

    private fun parseAlphaFloat(raw: String): Float {
        val s = raw.trim().lowercase()
        if (s == "none") return 0f
        return if (s.endsWith("%")) {
            s.dropLast(1).toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f) ?: 1f
        } else {
            s.toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f
        }
    }

    private fun parseAngleDegrees(raw: String): Float? {
        val hRaw = raw.trim().lowercase()
        if (hRaw == "none") return 0f
        return when {
            hRaw.endsWith("deg") -> hRaw.dropLast(3).toFloatOrNull()
            hRaw.endsWith("turn") -> hRaw.dropLast(4).toFloatOrNull()?.times(360f)
            hRaw.endsWith("grad") -> hRaw.dropLast(4).toFloatOrNull()?.times(0.9f)
            hRaw.endsWith("rad") -> hRaw.dropLast(3).toFloatOrNull()?.times((180.0 / PI).toFloat())
            else -> hRaw.toFloatOrNull()
        }
    }

    private fun parseOklabColor(raw: String): RgbaColor? {
        val open = raw.indexOf('(')
        val close = raw.lastIndexOf(')')
        if (open == -1 || close <= open) return null
        val inner = raw.substring(open + 1, close).trim()
        val slashIdx = findTopLevelSlash(inner)
        val args = if (slashIdx >= 0) {
            splitWhitespacePreservingParens(inner.substring(0, slashIdx)) + inner.substring(slashIdx + 1).trim()
        } else {
            splitWhitespacePreservingParens(inner)
        }
        if (args.size < 3) return null
        val l = args[0].trim().lowercase().let {
            when {
                it == "none" -> 0.0
                it.endsWith("%") -> it.dropLast(1).toDoubleOrNull()?.div(100.0)
                else -> it.toDoubleOrNull()
            }
        }?.coerceIn(0.0, 1.0) ?: return null
        val a = args[1].trim().lowercase().let {
            when {
                it == "none" -> 0.0
                it.endsWith("%") -> it.dropLast(1).toDoubleOrNull()?.div(100.0)?.times(0.4)
                else -> it.toDoubleOrNull()
            }
        } ?: return null
        val b = args[2].trim().lowercase().let {
            when {
                it == "none" -> 0.0
                it.endsWith("%") -> it.dropLast(1).toDoubleOrNull()?.div(100.0)?.times(0.4)
                else -> it.toDoubleOrNull()
            }
        } ?: return null
        val alpha = if (args.size >= 4) parseAlphaFloat(args[3]) else 1f
        return oklabToSrgb(l, a, b, alpha)
    }

    private fun parseOklchColor(raw: String): RgbaColor? {
        val open = raw.indexOf('(')
        val close = raw.lastIndexOf(')')
        if (open == -1 || close <= open) return null
        val inner = raw.substring(open + 1, close).trim()
        val slashIdx = findTopLevelSlash(inner)
        val args = if (slashIdx >= 0) {
            splitWhitespacePreservingParens(inner.substring(0, slashIdx)) + inner.substring(slashIdx + 1).trim()
        } else {
            splitWhitespacePreservingParens(inner)
        }
        if (args.size < 3) return null
        val l = args[0].trim().lowercase().let {
            when {
                it == "none" -> 0.0
                it.endsWith("%") -> it.dropLast(1).toDoubleOrNull()?.div(100.0)
                else -> it.toDoubleOrNull()
            }
        }?.coerceIn(0.0, 1.0) ?: return null
        val c = args[1].trim().lowercase().let {
            when {
                it == "none" -> 0.0
                it.endsWith("%") -> it.dropLast(1).toDoubleOrNull()?.div(100.0)?.times(0.4)
                else -> it.toDoubleOrNull()
            }
        }?.coerceAtLeast(0.0) ?: return null
        val hDeg = parseAngleDegrees(args[2])?.toDouble() ?: return null
        val hRad = hDeg * PI / 180.0
        val alpha = if (args.size >= 4) parseAlphaFloat(args[3]) else 1f
        return oklabToSrgb(l, c * cos(hRad), c * sin(hRad), alpha)
    }

    private fun srgbChannelToLinear(byteVal: Int): Double {
        val c = (byteVal.coerceIn(0, 255)) / 255.0
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun linearChannelToSrgbByte(v: Double): Int {
        val c = v.coerceIn(0.0, 1.0)
        val srgb = if (c <= 0.0031308) 12.92 * c else 1.055 * c.pow(1.0 / 2.4) - 0.055
        return (srgb * 255.0).roundToInt().coerceIn(0, 255)
    }

    private fun srgbToOklab(color: RgbaColor): Triple<Double, Double, Double> {
        val r = srgbChannelToLinear(color.r)
        val g = srgbChannelToLinear(color.g)
        val b = srgbChannelToLinear(color.b)
        val l = 0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b
        val m = 0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b
        val s = 0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b
        val l_ = kotlin.math.cbrt(l)
        val m_ = kotlin.math.cbrt(m)
        val s_ = kotlin.math.cbrt(s)
        val okL = 0.2104542553 * l_ + 0.7936177850 * m_ - 0.0040720468 * s_
        val okA = 1.9779984951 * l_ - 2.4285922050 * m_ + 0.4505937099 * s_
        val okB = 0.0259040371 * l_ + 0.7827717662 * m_ - 0.8086757660 * s_
        return Triple(okL, okA, okB)
    }

    private fun oklabToSrgb(L: Double, a: Double, b: Double, alpha: Float): RgbaColor {
        val l_ = L + 0.3963377774 * a + 0.2158037573 * b
        val m_ = L - 0.1055613458 * a - 0.0638541728 * b
        val s_ = L - 0.0894841775 * a - 1.2914855480 * b

        val l = l_ * l_ * l_
        val m = m_ * m_ * m_
        val s = s_ * s_ * s_

        val linR = +4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s
        val linG = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s
        val linB = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s

        return RgbaColor(
            linearChannelToSrgbByte(linR),
            linearChannelToSrgbByte(linG),
            linearChannelToSrgbByte(linB),
            (alpha * 255f).roundToInt().coerceIn(0, 255)
        )
    }

    private fun parseColorMix(raw: String): RgbaColor? {
        val open = raw.indexOf('(')
        val close = raw.lastIndexOf(')')
        if (open == -1 || close <= open) return null
        val args = splitTopLevelCommas(raw.substring(open + 1, close))
        if (args.size != 3) return null

        val methodToks = splitWhitespacePreservingParens(args[0].trim().lowercase())
        if (methodToks.size < 2 || methodToks[0] != "in") return null
        val colorSpace = methodToks[1]
        val hueMethod = if (methodToks.size >= 4 && methodToks[3] == "hue") methodToks[2] else "shorter"

        fun parseStop(rawStop: String): Pair<RgbaColor, Float?>? {
            val parts = splitWhitespacePreservingParens(rawStop.trim())
            if (parts.isEmpty()) return null
            var pct: Float? = null
            val colParts = ArrayList<String>(parts.size)
            for (tok in parts) {
                if (pct == null && tok.endsWith("%") && tok.dropLast(1).toFloatOrNull() != null) {
                    pct = tok.dropLast(1).toFloat() / 100f
                } else {
                    colParts.add(tok)
                }
            }
            if (colParts.isEmpty()) return null
            val color = parseCssColor(colParts.joinToString(" ")) ?: return null
            return color to pct
        }
        val (c1, p1Opt) = parseStop(args[1]) ?: return null
        val (c2, p2Opt) = parseStop(args[2]) ?: return null
        if (p1Opt != null && (p1Opt < 0f || p1Opt > 1f)) return null
        if (p2Opt != null && (p2Opt < 0f || p2Opt > 1f)) return null
        val w1: Double
        val w2: Double
        var alphaMult = 1.0
        when {
            p1Opt != null && p2Opt != null -> {
                val sum = (p1Opt + p2Opt).toDouble()
                if (sum <= 0.0) return null
                alphaMult = if (sum < 1.0) sum else 1.0
                w1 = p1Opt.toDouble() / sum
                w2 = p2Opt.toDouble() / sum
            }
            p1Opt != null -> {
                w1 = p1Opt.toDouble().coerceIn(0.0, 1.0)
                w2 = 1.0 - w1
            }
            p2Opt != null -> {
                w2 = p2Opt.toDouble().coerceIn(0.0, 1.0)
                w1 = 1.0 - w2
            }
            else -> {
                w1 = 0.5
                w2 = 0.5
            }
        }

        val alpha1 = c1.a / 255.0
        val alpha2 = c2.a / 255.0
        val a1 = alpha1 * w1
        val a2 = alpha2 * w2
        val premulAlpha = a1 + a2
        val outAlpha = (premulAlpha * alphaMult).coerceIn(0.0, 1.0)
        if (premulAlpha <= 1e-9) {
            return RgbaColor(0, 0, 0, 0)
        }

        return when (colorSpace) {
            "srgb" -> {
                val r = ((c1.r * a1 + c2.r * a2) / premulAlpha).roundToInt().coerceIn(0, 255)
                val g = ((c1.g * a1 + c2.g * a2) / premulAlpha).roundToInt().coerceIn(0, 255)
                val b = ((c1.b * a1 + c2.b * a2) / premulAlpha).roundToInt().coerceIn(0, 255)
                RgbaColor(r, g, b, (outAlpha * 255.0).roundToInt().coerceIn(0, 255))
            }
            "srgb-linear" -> {
                val r1 = srgbChannelToLinear(c1.r)
                val g1 = srgbChannelToLinear(c1.g)
                val b1 = srgbChannelToLinear(c1.b)
                val r2 = srgbChannelToLinear(c2.r)
                val g2 = srgbChannelToLinear(c2.g)
                val b2 = srgbChannelToLinear(c2.b)
                val linR = (r1 * a1 + r2 * a2) / premulAlpha
                val linG = (g1 * a1 + g2 * a2) / premulAlpha
                val linB = (b1 * a1 + b2 * a2) / premulAlpha
                RgbaColor(
                    linearChannelToSrgbByte(linR),
                    linearChannelToSrgbByte(linG),
                    linearChannelToSrgbByte(linB),
                    (outAlpha * 255.0).roundToInt().coerceIn(0, 255)
                )
            }
            "oklab" -> {
                val (l1, oa1, ob1) = srgbToOklab(c1)
                val (l2, oa2, ob2) = srgbToOklab(c2)
                val mixL = (l1 * a1 + l2 * a2) / premulAlpha
                val mixA = (oa1 * a1 + oa2 * a2) / premulAlpha
                val mixB = (ob1 * a1 + ob2 * a2) / premulAlpha
                oklabToSrgb(mixL, mixA, mixB, outAlpha.toFloat())
            }
            "oklch" -> {
                val (l1, oa1, ob1) = srgbToOklab(c1)
                val (l2, oa2, ob2) = srgbToOklab(c2)
                val ch1 = hypot(oa1, ob1)
                val ch2 = hypot(oa2, ob2)
                val hasHue1 = ch1 > 1e-6 && alpha1 > 1e-6
                val hasHue2 = ch2 > 1e-6 && alpha2 > 1e-6
                val h1 = if (hasHue1) ((atan2(ob1, oa1) * 180.0 / PI) + 360.0) % 360.0 else Double.NaN
                val h2 = if (hasHue2) ((atan2(ob2, oa2) * 180.0 / PI) + 360.0) % 360.0 else Double.NaN
                val mixL = (l1 * a1 + l2 * a2) / premulAlpha
                val mixC = (ch1 * a1 + ch2 * a2) / premulAlpha
                val mixH = interpolatePolarHue(h1, h2, w2, hueMethod)
                val rad = mixH * PI / 180.0
                oklabToSrgb(mixL, mixC * cos(rad), mixC * sin(rad), outAlpha.toFloat())
            }
            "hsl" -> {
                val (h1, s1, l1) = srgbToHsl(c1)
                val (h2, s2, l2) = srgbToHsl(c2)
                val hasHue1 = s1 > 1e-5 && alpha1 > 1e-6
                val hasHue2 = s2 > 1e-5 && alpha2 > 1e-6
                val eh1 = if (hasHue1) h1 else Double.NaN
                val eh2 = if (hasHue2) h2 else Double.NaN
                val mixH = interpolatePolarHue(eh1, eh2, w2, hueMethod).toFloat()
                val mixS = ((s1 * a1 + s2 * a2) / premulAlpha).toFloat().coerceIn(0f, 1f)
                val mixL = ((l1 * a1 + l2 * a2) / premulAlpha).toFloat().coerceIn(0f, 1f)
                hslToRgba(mixH, mixS, mixL, outAlpha.toFloat())
            }
            else -> null
        }
    }

    private fun interpolatePolarHue(h1: Double, h2: Double, t: Double, hueMethod: String): Double {
        if (h1.isNaN() && h2.isNaN()) return 0.0
        if (h1.isNaN()) return h2
        if (h2.isNaN()) return h1
        var a = ((h1 % 360.0) + 360.0) % 360.0
        var b = ((h2 % 360.0) + 360.0) % 360.0
        when (hueMethod) {
            "shorter" -> {
                val diff = b - a
                if (diff > 180.0) a += 360.0 else if (diff < -180.0) b += 360.0
            }
            "longer" -> {
                val diff = b - a
                if (diff in 0.0..180.0) a += 360.0
                else if (diff in -180.0..0.0) b += 360.0
            }
            "increasing" -> if (b < a) b += 360.0
            "decreasing" -> if (a < b) a += 360.0
        }
        return (((a + (b - a) * t) % 360.0) + 360.0) % 360.0
    }

    private fun srgbToHsl(c: RgbaColor): Triple<Double, Double, Double> {
        val r = c.r / 255.0
        val g = c.g / 255.0
        val b = c.b / 255.0
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val l = (mx + mn) * 0.5
        val d = mx - mn
        if (d < 1e-9) return Triple(0.0, 0.0, l)
        val s = if (l > 0.5) d / (2.0 - mx - mn) else d / (mx + mn)
        val h = when (mx) {
            r -> ((g - b) / d + (if (g < b) 6.0 else 0.0)) * 60.0
            g -> ((b - r) / d + 2.0) * 60.0
            else -> ((r - g) / d + 4.0) * 60.0
        }
        return Triple(h, s, l)
    }

    private fun hslToRgba(hDeg: Float, s: Float, l: Float, a: Float): RgbaColor {
        val hue = ((hDeg % 360f) + 360f) % 360f
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs(((hue / 60f) % 2f) - 1f))
        val m = l - c / 2f
        val (rf, gf, bf) = when {
            hue < 60f -> Triple(c, x, 0f)
            hue < 120f -> Triple(x, c, 0f)
            hue < 180f -> Triple(0f, c, x)
            hue < 240f -> Triple(0f, x, c)
            hue < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return RgbaColor(
            ((rf + m) * 255f).roundToInt().coerceIn(0, 255),
            ((gf + m) * 255f).roundToInt().coerceIn(0, 255),
            ((bf + m) * 255f).roundToInt().coerceIn(0, 255),
            (a * 255f).roundToInt().coerceIn(0, 255)
        )
    }

    private fun parseHslColor(raw: String): RgbaColor? {
        val open = raw.indexOf('(')
        val close = raw.lastIndexOf(')')
        if (open == -1 || close <= open) return null
        val inner = raw.substring(open + 1, close).trim()
        val slashIdx = findTopLevelSlash(inner)
        val mainArgs = if (slashIdx >= 0) {
            splitSpaceOrCommaPreservingParens(inner.substring(0, slashIdx)) + inner.substring(slashIdx + 1).trim()
        } else {
            splitSpaceOrCommaPreservingParens(inner)
        }
        if (mainArgs.size < 3) return null
        val hDeg = parseAngleDegrees(mainArgs[0]) ?: return null
        val s = mainArgs[1].trim().lowercase().let {
            if (it == "none") 0f else it.removeSuffix("%").toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f)
        } ?: return null
        val l = mainArgs[2].trim().lowercase().let {
            if (it == "none") 0f else it.removeSuffix("%").toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f)
        } ?: return null
        val a = if (mainArgs.size >= 4) parseAlphaFloat(mainArgs[3]) else 1f
        return hslToRgba(hDeg, s, l, a)
    }

    /**
     * Pre-tokenizes a CSS property value string into nested [WebDeferredVarToken] segments for `var(...)`.
     */
    fun tokenizeVarExpression(rawValue: String): List<WebDeferredVarToken> {
        val tokens = ArrayList<WebDeferredVarToken>()
        val len = rawValue.length
        var i = 0
        var litStart = 0
        while (i < len) {
            val isVar = i + 4 <= len &&
                rawValue.regionMatches(i, "var(", 0, 4, ignoreCase = true) &&
                (i == 0 || (!rawValue[i - 1].isLetterOrDigit() && rawValue[i - 1] != '-' && rawValue[i - 1] != '_'))
            if (!isVar) {
                i++
                continue
            }
            if (i > litStart) {
                tokens.add(WebDeferredVarToken.Literal(rawValue.substring(litStart, i)))
            }
            val closeParen = findMatchingParen(rawValue, i + 3)
            if (closeParen == -1) {
                tokens.add(WebDeferredVarToken.Literal(rawValue.substring(i)))
                return tokens
            }
            val inner = rawValue.substring(i + 4, closeParen)
            val comma = findTopLevelComma(inner)
            val varName = if (comma >= 0) inner.substring(0, comma).trim() else inner.trim()
            val fallbackTokens = if (comma >= 0) {
                tokenizeVarExpression(inner.substring(comma + 1).trim())
            } else {
                emptyList()
            }
            tokens.add(WebDeferredVarToken.VarRef(name = varName, fallback = fallbackTokens))
            i = closeParen + 1
            litStart = i
        }
        if (litStart < len) {
            tokens.add(WebDeferredVarToken.Literal(rawValue.substring(litStart)))
        }
        return tokens
    }

    /**
     * Resolves pre-tokenized [WebDeferredVarToken] nodes against [customProperties] up to [depth] <= 16.
     */
    fun resolveVarTokens(
        tokens: List<WebDeferredVarToken>,
        customProperties: Map<String, String>,
        depth: Int = 0
    ): String {
        if (tokens.isEmpty() || depth > 16) return ""
        if (tokens.size == 1 && tokens[0] is WebDeferredVarToken.Literal) {
            return (tokens[0] as WebDeferredVarToken.Literal).text
        }
        val sb = StringBuilder()
        for (tok in tokens) {
            when (tok) {
                is WebDeferredVarToken.Literal -> sb.append(tok.text)
                is WebDeferredVarToken.VarRef -> {
                    val rawRefVal = customProperties[tok.name]
                    if (rawRefVal != null) {
                        val resolved = if (HAS_VAR_REGEX.containsMatchIn(rawRefVal)) {
                            resolveVarTokens(tokenizeVarExpression(rawRefVal), customProperties, depth + 1)
                        } else {
                            rawRefVal
                        }
                        if (resolved.isNotEmpty()) {
                            sb.append(resolved)
                        } else if (tok.fallback.isNotEmpty()) {
                            sb.append(resolveVarTokens(tok.fallback, customProperties, depth + 1))
                        }
                    } else if (tok.fallback.isNotEmpty()) {
                        sb.append(resolveVarTokens(tok.fallback, customProperties, depth + 1))
                    }
                }
            }
        }
        return sb.toString().trim()
    }

    private fun stripComments(css: String): String {
        if (!css.contains("/*")) return css
        val sb = StringBuilder(css.length)
        var i = 0
        val len = css.length
        var inQuote: Char? = null
        while (i < len) {
            val c = css[i]
            if (inQuote != null) {
                sb.append(c)
                if (c == '\\' && i + 1 < len) {
                    sb.append(css[i + 1])
                    i += 2
                    continue
                }
                if (c == inQuote) inQuote = null
                i++
            } else if (c == '\\') {
                sb.append(c)
                if (i + 1 < len) {
                    sb.append(css[i + 1])
                    i += 2
                } else {
                    i++
                }
            } else if (c == '/' && i + 1 < len && css[i + 1] == '*') {
                val end = css.indexOf("*/", i + 2)
                i = if (end < 0) len else end + 2
            } else {
                if (c == '\'' || c == '"') inQuote = c
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    private fun combineMediaHeaders(parent: String?, child: String?): String? {
        val p = parent?.trim()?.takeIf { it.isNotEmpty() }
        val c = child?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            p == null -> c
            c == null -> p
            else -> {
                val pBranches = splitTopLevelCommas(p)
                val cBranches = splitTopLevelCommas(c)
                if (pBranches.size <= 1 && cBranches.size <= 1) {
                    "$p and $c"
                } else {
                    val combined = ArrayList<String>(pBranches.size * cBranches.size)
                    for (pb in pBranches) {
                        for (cb in cBranches) {
                            combined.add("$pb and $cb")
                        }
                    }
                    combined.joinToString(", ")
                }
            }
        }
    }

    private fun findMatchingBrace(text: String, openBraceIdx: Int): Int {
        var depth = 0
        var inSingle = false
        var inDouble = false
        var i = openBraceIdx
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == '\\' -> if (i + 1 < text.length) i++
                ch == '\'' && !inDouble -> inSingle = !inSingle
                ch == '"' && !inSingle -> inDouble = !inDouble
                !inSingle && !inDouble && ch == '{' -> depth++
                !inSingle && !inDouble && ch == '}' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private fun findMatchingParen(text: String, openParenIdx: Int): Int {
        var depth = 0
        var inSingle = false
        var inDouble = false
        var i = openParenIdx
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == '\\' -> if (i + 1 < text.length) i++
                ch == '\'' && !inDouble -> inSingle = !inSingle
                ch == '"' && !inSingle -> inDouble = !inDouble
                !inSingle && !inDouble && ch == '(' -> depth++
                !inSingle && !inDouble && ch == ')' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private fun findMatchingBracket(text: String, openBracketIdx: Int): Int {
        var depth = 0
        var inSingle = false
        var inDouble = false
        var i = openBracketIdx
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == '\\' -> if (i + 1 < text.length) i++
                ch == '\'' && !inDouble -> inSingle = !inSingle
                ch == '"' && !inSingle -> inDouble = !inDouble
                !inSingle && !inDouble && ch == '[' -> depth++
                !inSingle && !inDouble && ch == ']' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private fun findTopLevelComma(text: String): Int {
        var paren = 0
        var bracket = 0
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == '\\' -> if (i + 1 < text.length) i++
                ch == '\'' && !inDouble -> inSingle = !inSingle
                ch == '"' && !inSingle -> inDouble = !inDouble
                !inSingle && !inDouble && ch == '(' -> paren++
                !inSingle && !inDouble && ch == ')' -> if (paren > 0) paren--
                !inSingle && !inDouble && ch == '[' -> bracket++
                !inSingle && !inDouble && ch == ']' -> if (bracket > 0) bracket--
                !inSingle && !inDouble && paren == 0 && bracket == 0 && ch == ',' -> return i
            }
            i++
        }
        return -1
    }

    private fun splitTopLevelCommas(text: String): List<String> {
        val result = ArrayList<String>()
        var paren = 0
        var bracket = 0
        var inSingle = false
        var inDouble = false
        var start = 0
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == '\\' -> if (i + 1 < text.length) i++
                ch == '\'' && !inDouble -> inSingle = !inSingle
                ch == '"' && !inSingle -> inDouble = !inDouble
                !inSingle && !inDouble && ch == '(' -> paren++
                !inSingle && !inDouble && ch == ')' -> if (paren > 0) paren--
                !inSingle && !inDouble && ch == '[' -> bracket++
                !inSingle && !inDouble && ch == ']' -> if (bracket > 0) bracket--
                !inSingle && !inDouble && paren == 0 && bracket == 0 && ch == ',' -> {
                    val seg = text.substring(start, i).trim()
                    if (seg.isNotEmpty()) result.add(seg)
                    start = i + 1
                }
            }
            i++
        }
        val tail = text.substring(start).trim()
        if (tail.isNotEmpty()) result.add(tail)
        return result
    }

    private fun splitWhitespacePreservingParens(text: String): List<String> {
        val result = ArrayList<String>()
        val cur = StringBuilder()
        var paren = 0
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == '\\' -> {
                    val escEnd = scanCssEscapeEnd(text, i)
                    cur.append(text, i, escEnd)
                    i = escEnd
                    continue
                }
                ch == '\'' && !inDouble -> {
                    inSingle = !inSingle
                    cur.append(ch)
                }
                ch == '"' && !inSingle -> {
                    inDouble = !inDouble
                    cur.append(ch)
                }
                !inSingle && !inDouble && ch == '(' -> {
                    paren++
                    cur.append(ch)
                }
                !inSingle && !inDouble && ch == ')' -> {
                    if (paren > 0) paren--
                    cur.append(ch)
                }
                !inSingle && !inDouble && paren == 0 && ch.isWhitespace() -> {
                    if (cur.isNotEmpty()) {
                        result.add(cur.toString())
                        cur.setLength(0)
                    }
                }
                else -> cur.append(ch)
            }
            i++
        }
        if (cur.isNotEmpty()) result.add(cur.toString())
        return result
    }

    private fun tokenizeSelectorChain(selector: String): List<String>? {
        val tokens = ArrayList<String>()
        val cur = StringBuilder()
        var paren = 0
        var bracket = 0
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < selector.length) {
            val ch = selector[i]
            when {
                ch == '\\' -> {
                    val escEnd = scanCssEscapeEnd(selector, i)
                    cur.append(selector, i, escEnd)
                    i = escEnd
                    continue
                }
                ch == '\'' && !inDouble -> {
                    inSingle = !inSingle
                    cur.append(ch)
                }
                ch == '"' && !inSingle -> {
                    inDouble = !inDouble
                    cur.append(ch)
                }
                !inSingle && !inDouble && ch == '(' -> {
                    paren++
                    cur.append(ch)
                }
                !inSingle && !inDouble && ch == ')' -> {
                    if (paren == 0) return null
                    paren--
                    cur.append(ch)
                }
                !inSingle && !inDouble && ch == '[' -> {
                    bracket++
                    cur.append(ch)
                }
                !inSingle && !inDouble && ch == ']' -> {
                    if (bracket == 0) return null
                    bracket--
                    cur.append(ch)
                }
                !inSingle && !inDouble && paren == 0 && bracket == 0 && ch.isWhitespace() -> {
                    if (cur.isNotEmpty()) {
                        tokens.add(cur.toString())
                        cur.setLength(0)
                    }
                }
                !inSingle && !inDouble && paren == 0 && bracket == 0 && (ch == '>' || ch == '+' || ch == '~') -> {
                    if (cur.isNotEmpty()) {
                        tokens.add(cur.toString())
                        cur.setLength(0)
                    }
                    tokens.add(ch.toString())
                }
                else -> cur.append(ch)
            }
            i++
        }
        if (paren != 0 || bracket != 0 || inSingle || inDouble) return null
        if (cur.isNotEmpty()) tokens.add(cur.toString())
        return tokens
    }

    internal fun scanCssEscapeEnd(text: String, backslashIdx: Int): Int {
        val len = text.length
        if (backslashIdx + 1 >= len) return len
        val next = text[backslashIdx + 1]
        if (next == '\n' || next == '\u000C') return backslashIdx + 2
        if (next == '\r') {
            return if (backslashIdx + 2 < len && text[backslashIdx + 2] == '\n') backslashIdx + 3 else backslashIdx + 2
        }
        if (isCssHexDigit(next)) {
            var hexEnd = backslashIdx + 1
            while (hexEnd < len && hexEnd - (backslashIdx + 1) < 6 && isCssHexDigit(text[hexEnd])) {
                hexEnd++
            }
            if (hexEnd < len) {
                val ws = text[hexEnd]
                if (ws == ' ' || ws == '\t' || ws == '\n' || ws == '\u000C') {
                    hexEnd++
                } else if (ws == '\r') {
                    hexEnd += if (hexEnd + 1 < len && text[hexEnd + 1] == '\n') 2 else 1
                }
            }
            return hexEnd
        }
        return backslashIdx + 2
    }

    internal fun scanCssIdent(text: String, start: Int): Int {
        var i = start
        val len = text.length
        while (i < len) {
            val c = text[i]
            if (c == '\\') {
                if (i + 1 < len) {
                    val next = text[i + 1]
                    if (next == '\n' || next == '\r' || next == '\u000C') break
                }
                i = scanCssEscapeEnd(text, i)
                continue
            }
            if (c.isLetterOrDigit() || c == '-' || c == '_' || c.code >= 0x80) {
                i++
            } else {
                break
            }
        }
        return i
    }

    private fun parseListStyleType(raw: String): CssListStyleType? {
        val trimmed = raw.trim()
        if (trimmed == "\"\"" || trimmed == "''") return CssListStyleType.NONE
        return CssListStyleType.fromCss(trimmed)
    }

    private fun formatRgbaCss(c: RgbaColor): String {
        return if (c.a >= 255) {
            "rgb(${c.r}, ${c.g}, ${c.b})"
        } else {
            val alphaRounded = ((c.a / 255f) * 1000f).roundToInt() / 1000f
            "rgba(${c.r}, ${c.g}, ${c.b}, $alphaRounded)"
        }
    }

    private fun unescapeIdent(raw: String): String = decodeCssStringEscapes(raw)
}
