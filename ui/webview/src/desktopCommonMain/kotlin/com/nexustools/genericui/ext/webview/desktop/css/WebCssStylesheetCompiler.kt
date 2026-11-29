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
import com.nexustools.genericui.style.transition.CssTimingFunction
import com.nexustools.genericui.style.transition.CssTransitionSpec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Compiles CSS stylesheet text, `@import` trees, `@media` blocks, `@keyframes`, Selectors L4 chains,
 * static declarations (`ComponentStyle`), and pre-tokenized `var(...)` declarations into a
 * viewport-independent [WebCompiledStyleSheet].
 */
object WebCssStylesheetCompiler {

    private const val MAX_IMPORT_DEPTH = 8

    private val CSS_COMMENTS_REGEX = Regex("""/\*[\s\S]*?\*/""")
    private val IMPORT_RULE_REGEX = Regex(
        """@import\s+(?:url\(\s*(['"]?)([^'")]+)\1\s*\)|(['"])([^'"]+)\3)\s*([^;]*);""",
        RegexOption.IGNORE_CASE
    )
    private val IMPORTANT_SUFFIX_REGEX = Regex("""!\s*important\s*$""", RegexOption.IGNORE_CASE)
    private val HAS_VAR_REGEX = Regex("""\bvar\s*\(""", RegexOption.IGNORE_CASE)
    private val HAS_MATH_REGEX = Regex("""\b(calc|min|max|clamp)\s*\(""", RegexOption.IGNORE_CASE)
    private val KEYFRAME_SPLIT_REGEX = Regex("""\s*,\s*""")

    private val DEFERRED_KEYWORDS = setOf("inherit", "initial", "unset", "revert")

    private val KNOWN_SUPPORTED_EXTRA_PROPS = setOf(
        "appearance", "-webkit-appearance", "object-position", "fill", "stroke",
        "stroke-width", "container-type", "container-name", "container",
        "grid-template-columns", "grid-template-rows", "grid-template-areas",
        "border-top-left-radius", "border-top-right-radius",
        "border-bottom-right-radius", "border-bottom-left-radius",
        "text-decoration", "text-decoration-line", "user-select", "-webkit-user-select",
        "aspect-ratio", "backdrop-filter", "-webkit-backdrop-filter"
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

    private fun parseBlocks(
        css: String,
        mediaHeader: String?,
        ctx: CompileContext,
        parentSelectors: List<String> = emptyList(),
        activeLayerName: String? = null,
        activeLayerOrder: Int = Int.MAX_VALUE,
        activeContainerQuery: String? = null
    ) {
        val mediaQuery = mediaHeader?.takeIf { it.isNotBlank() }?.let { CssMediaQuery.parse(it) }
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
                    ch == '\\' && (inSingle || inDouble) -> j++
                    ch == '\'' && !inDouble -> inSingle = !inSingle
                    ch == '"' && !inSingle -> inDouble = !inDouble
                    !inSingle && !inDouble && ch == '{' -> {
                        braceIdx = j
                        break
                    }
                    !inSingle && !inDouble && ch == ';' -> {
                        semiIdx = j
                        break
                    }
                }
                j++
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
                val lowerHeader = header.lowercase()
                when {
                    lowerHeader.startsWith("@media") -> {
                        val subMedia = header.substring(6).trim()
                        val combined = combineMediaHeaders(mediaHeader, subMedia)
                        parseBlocks(
                            css = body,
                            mediaHeader = combined,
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
                    else -> Unit
                }
                continue
            }

            val expandedSelectors = expandNestedSelectorHeaders(parentSelectors, header)
            val compiledSelectors = expandedSelectors.flatMap { compileSelectorList(it) }
            if (compiledSelectors.isEmpty()) continue

            val (declsText, nestedBlocks) = splitDeclarationsAndNestedRules(body)
            if (declsText.isNotBlank()) {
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
            if (nestedBlocks.isNotEmpty()) {
                val rebuiltNestedCss = buildString {
                    for ((nHeader, nBody) in nestedBlocks) {
                        append(nHeader).append(" { ").append(nBody).append(" }\n")
                    }
                }
                parseBlocks(
                    css = rebuiltNestedCss,
                    mediaHeader = mediaHeader,
                    ctx = ctx,
                    parentSelectors = expandedSelectors,
                    activeLayerName = activeLayerName,
                    activeLayerOrder = activeLayerOrder,
                    activeContainerQuery = activeContainerQuery
                )
            }
        }
    }

    private fun expandNestedSelectorHeaders(parentSelectors: List<String>, rawHeader: String): List<String> {
        val ownSelectors = splitTopLevelCommas(rawHeader).map { it.trim() }.filter { it.isNotEmpty() }
        if (parentSelectors.isEmpty()) return ownSelectors
        val out = ArrayList<String>(parentSelectors.size * ownSelectors.size)
        for (p in parentSelectors) {
            for (n in ownSelectors) {
                if (n.contains('&')) {
                    out.add(n.replace("&", p))
                } else if (n.startsWith(">") || n.startsWith("+") || n.startsWith("~")) {
                    out.add("$p $n")
                } else {
                    out.add("$p $n")
                }
            }
        }
        return out
    }

    private fun splitDeclarationsAndNestedRules(body: String): Pair<String, List<Pair<String, String>>> {
        val decls = StringBuilder()
        val nested = ArrayList<Pair<String, String>>()
        var i = 0
        val len = body.length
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
                    ch == '\\' && (inSingle || inDouble) -> j++
                    ch == '\'' && !inDouble -> inSingle = !inSingle
                    ch == '"' && !inSingle -> inDouble = !inDouble
                    !inSingle && !inDouble && ch == '(' -> paren++
                    !inSingle && !inDouble && ch == ')' -> if (paren > 0) paren--
                    !inSingle && !inDouble && paren == 0 && ch == '{' -> {
                        braceIdx = j
                        break
                    }
                    !inSingle && !inDouble && paren == 0 && ch == ';' -> {
                        semiIdx = j
                        break
                    }
                }
                j++
            }
            if (braceIdx != -1) {
                val nHeader = body.substring(i, braceIdx).trim()
                val close = findMatchingBrace(body, braceIdx)
                val nBody = if (close > braceIdx) body.substring(braceIdx + 1, close) else ""
                if (nHeader.isNotEmpty()) nested.add(nHeader to nBody)
                i = if (close != -1) close + 1 else len
            } else {
                val end = if (semiIdx != -1) semiIdx else len
                val stmt = body.substring(i, end).trim()
                if (stmt.isNotEmpty()) {
                    decls.append(stmt).append(';')
                }
                i = if (semiIdx != -1) semiIdx + 1 else len
            }
        }
        return decls.toString() to nested
    }

    private fun parseDescriptorMap(body: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val len = body.length
        var start = 0
        var paren = 0
        var inSingle = false
        var inDouble = false
        for (i in 0..len) {
            val atEnd = i == len
            val ch = if (!atEnd) body[i] else ';'
            if (!atEnd) {
                if (ch == '\\' && (inSingle || inDouble)) continue
                if (ch == '\'' && !inDouble) { inSingle = !inSingle; continue }
                if (ch == '"' && !inSingle) { inDouble = !inDouble; continue }
                if (!inSingle && !inDouble) {
                    if (ch == '(') { paren++; continue }
                    if (ch == ')' && paren > 0) { paren--; continue }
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
        val isSelectors = ArrayList<WebCompiledSelector>()
        val whereSelectors = ArrayList<WebCompiledSelector>()
        val hasSelectors = ArrayList<WebCompiledSelector>()
        val hostSelectors = ArrayList<WebCompiledSelector>()
        val slottedSelectors = ArrayList<WebCompiledSelector>()
        var pseudoElement: String? = null

        var specIds = 0
        var specAttrs = 0
        var specTypes = 0

        if (rawCompound[0] == '*') {
            i = 1
        } else if (rawCompound[0].isLetter() || rawCompound[0] == '_' || rawCompound[0] == '-') {
            val start = i
            while (i < len && (rawCompound[i].isLetterOrDigit() || rawCompound[i] == '-' || rawCompound[i] == '_')) i++
            tagName = rawCompound.substring(start, i).lowercase()
            specTypes += 1
        }

        while (i < len) {
            when (rawCompound[i]) {
                '#' -> {
                    i++
                    val start = i
                    while (i < len && isIdentChar(rawCompound[i])) i++
                    val idVal = unescapeIdent(rawCompound.substring(start, i))
                    if (idVal.isEmpty()) return null
                    ids.add(idVal)
                    specIds += 1
                }
                '.' -> {
                    i++
                    val start = i
                    while (i < len && isIdentChar(rawCompound[i])) i++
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
                    while (i < len && (rawCompound[i].isLetterOrDigit() || rawCompound[i] == '-' || rawCompound[i] == '_')) i++
                    val pseudoName = rawCompound.substring(start, i).lowercase()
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
                        val inner = arg?.let { compileSelectorList(it) }.orEmpty()
                        slottedSelectors.addAll(inner)
                        specAttrs += 1
                        val maxInner = inner.maxOrNull()
                        if (maxInner != null) {
                            specIds += maxInner.specificityIds
                            specAttrs += maxInner.specificityAttrs
                            specTypes += maxInner.specificityTypes
                        }
                        continue
                    }

                    if (doubleColon || pseudoName == "before" || pseudoName == "after" || pseudoName == "placeholder" ||
                        pseudoName == "first-line" || pseudoName == "first-letter" || pseudoName == "selection"
                    ) {
                        pseudoElement = pseudoName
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
                            if (!arg.isNullOrBlank()) {
                                val inner = compileSelectorList(arg)
                                hostSelectors.addAll(inner)
                                val maxInner = inner.maxOrNull()
                                if (maxInner != null) {
                                    specIds += maxInner.specificityIds
                                    specAttrs += maxInner.specificityAttrs
                                    specTypes += maxInner.specificityTypes
                                }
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
                        "not" -> {
                            val inner = arg?.let { compileSelectorList(it) }.orEmpty()
                            notSelectors.addAll(inner)
                            val maxInner = inner.maxOrNull()
                            if (maxInner != null) {
                                specIds += maxInner.specificityIds
                                specAttrs += maxInner.specificityAttrs
                                specTypes += maxInner.specificityTypes
                            }
                        }
                        "is" -> {
                            val inner = arg?.let { compileSelectorList(it) }.orEmpty()
                            isSelectors.addAll(inner)
                            val maxInner = inner.maxOrNull()
                            if (maxInner != null) {
                                specIds += maxInner.specificityIds
                                specAttrs += maxInner.specificityAttrs
                                specTypes += maxInner.specificityTypes
                            }
                        }
                        "where" -> {
                            val inner = arg?.let { compileSelectorList(it) }.orEmpty()
                            whereSelectors.addAll(inner)
                            // :where() always contributes 0 specificity
                        }
                        "has" -> {
                            val inner = arg?.let { compileSelectorList(it, allowLeadingCombinator = true) }.orEmpty()
                            hasSelectors.addAll(inner)
                            val maxInner = inner.maxOrNull()
                            if (maxInner != null) {
                                specIds += maxInner.specificityIds
                                specAttrs += maxInner.specificityAttrs
                                specTypes += maxInner.specificityTypes
                            }
                        }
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
                isSelectors = isSelectors,
                whereSelectors = whereSelectors,
                hasSelectors = hasSelectors,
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
        for (i in 0..len) {
            val atEnd = i == len
            val ch = if (!atEnd) stripped[i] else ';'
            if (!atEnd) {
                if (ch == '\\' && (inSingle || inDouble)) continue
                if (ch == '\'' && !inDouble) {
                    inSingle = !inSingle
                    continue
                }
                if (ch == '"' && !inSingle) {
                    inDouble = !inDouble
                    continue
                }
                if (!inSingle && !inDouble) {
                    if (ch == '(') {
                        paren++
                        continue
                    }
                    if (ch == ')' && paren > 0) {
                        paren--
                        continue
                    }
                }
            }
            if ((ch == ';' && !inSingle && !inDouble && paren == 0) || atEnd) {
                val decl = stripped.substring(start, i).trim()
                start = i + 1
                if (decl.isEmpty()) continue
                val colon = decl.indexOf(':')
                if (colon <= 0) continue
                val rawName = decl.substring(0, colon).trim()
                val rawValWithImp = decl.substring(colon + 1).trim()
                if (rawName.isEmpty() || rawValWithImp.isEmpty()) continue

                val important = IMPORTANT_SUFFIX_REGEX.containsMatchIn(rawValWithImp)
                val cleanVal = if (important) {
                    rawValWithImp.replace(IMPORTANT_SUFFIX_REGEX, "").trim()
                } else {
                    rawValWithImp
                }
                if (cleanVal.isEmpty()) continue

                if (rawName.startsWith("--")) {
                    customPropsOut[rawName] = cleanVal
                    continue
                }

                val normName = rawName.lowercase()
                val lowerVal = cleanVal.lowercase()
                val needsDefer = HAS_VAR_REGEX.containsMatchIn(cleanVal) ||
                    lowerVal in DEFERRED_KEYWORDS ||
                    (lowerVal.contains("currentcolor") && normName != "color")
                if (needsDefer) {
                    val tokens = if (HAS_VAR_REGEX.containsMatchIn(cleanVal)) {
                        tokenizeVarExpression(cleanVal)
                    } else {
                        listOf(WebDeferredVarToken.Literal(cleanVal))
                    }
                    deferredOut.add(
                        WebDeferredVarDecl(
                            propertyName = normName,
                            cssProperty = CssProperty.fromCssName(normName),
                            important = important,
                            rawValue = cleanVal,
                            tokens = tokens,
                            hasMathFunc = HAS_MATH_REGEX.containsMatchIn(cleanVal)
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
                val disp = parseDisplayValue(value)
                if (disp != null) applyBlock { display = disp }
                if (disp == null || value.lowercase() != disp.cssValue) {
                    recordExtra("display", value.lowercase())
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
            "list-style-type" -> CssListStyleType.fromCss(value)?.let { applyBlock { listStyleType = it } } ?: run { appliedToTyped = false }
            "content" -> {
                CssContentValue.parse(value)?.let { applyBlock { content = it } }
                recordExtra("content", value)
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
                val parsedImg = parseBackgroundImageValue(value)
                if (parsedImg != null) {
                    applyBlock { backgroundImage = parsedImg }
                    parsedAny = true
                }
                val tokens = splitWhitespacePreservingParens(value)
                var slashPrevIsPos = false
                for (tok in tokens) {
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
                val first = splitWhitespacePreservingParens(value).firstOrNull()
                val lst = first?.let { CssListStyleType.fromCss(it) }
                if (lst != null) {
                    applyBlock { listStyleType = lst }
                    true
                } else {
                    false
                }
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
        return if (t.endsWith("%")) {
            t.dropLast(1).toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f)
        } else {
            t.toFloatOrNull()?.coerceIn(0f, 1f)
        }
    }

    private fun parseBackgroundImageValue(value: String): CssBackgroundImage? {
        val trimmed = value.trim()
        if (trimmed.equals("none", ignoreCase = true)) return CssBackgroundImage.NONE
        return CssBackgroundImage.parse(trimmed)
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
            "inline-flex" -> CssDisplay.FLEX
            "inline-grid" -> CssDisplay.GRID
            "list-item" -> CssDisplay.BLOCK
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

    private fun parseRgbColor(raw: String): RgbaColor? {
        val open = raw.indexOf('(')
        val close = raw.lastIndexOf(')')
        if (open == -1 || close <= open) return null
        val inner = raw.substring(open + 1, close).trim()
        val slashSplit = inner.split('/')
        val mainArgs = if (slashSplit.size == 2) {
            slashSplit[0].trim().split(Regex("""[\s,]+""")).filter { it.isNotEmpty() } + slashSplit[1].trim()
        } else {
            inner.split(Regex("""[\s,]+""")).filter { it.isNotEmpty() }
        }
        if (mainArgs.size < 3) return null
        fun parseChan(tok: String): Int? {
            val s = tok.trim()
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
        val s = raw.trim()
        return if (s.endsWith("%")) {
            s.dropLast(1).toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f) ?: 1f
        } else {
            s.toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f
        }
    }

    private fun parseAngleDegrees(raw: String): Float? {
        val hRaw = raw.trim().lowercase()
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
        val slashSplit = inner.split('/')
        val args = (if (slashSplit.size == 2) {
            slashSplit[0].trim().split(Regex("""\s+""")).filter { it.isNotEmpty() } + slashSplit[1].trim()
        } else {
            inner.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        })
        if (args.size < 3) return null
        val l = args[0].let {
            if (it.endsWith("%")) it.dropLast(1).toDoubleOrNull()?.div(100.0) else it.toDoubleOrNull()
        } ?: return null
        val a = args[1].let {
            if (it.endsWith("%")) it.dropLast(1).toDoubleOrNull()?.div(100.0)?.times(0.4) else it.toDoubleOrNull()
        } ?: return null
        val b = args[2].let {
            if (it.endsWith("%")) it.dropLast(1).toDoubleOrNull()?.div(100.0)?.times(0.4) else it.toDoubleOrNull()
        } ?: return null
        val alpha = if (args.size >= 4) parseAlphaFloat(args[3]) else 1f
        return oklabToSrgb(l, a, b, alpha)
    }

    private fun parseOklchColor(raw: String): RgbaColor? {
        val open = raw.indexOf('(')
        val close = raw.lastIndexOf(')')
        if (open == -1 || close <= open) return null
        val inner = raw.substring(open + 1, close).trim()
        val slashSplit = inner.split('/')
        val args = (if (slashSplit.size == 2) {
            slashSplit[0].trim().split(Regex("""\s+""")).filter { it.isNotEmpty() } + slashSplit[1].trim()
        } else {
            inner.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        })
        if (args.size < 3) return null
        val l = args[0].let {
            if (it.endsWith("%")) it.dropLast(1).toDoubleOrNull()?.div(100.0) else it.toDoubleOrNull()
        } ?: return null
        val c = args[1].let {
            if (it.endsWith("%")) it.dropLast(1).toDoubleOrNull()?.div(100.0)?.times(0.4) else it.toDoubleOrNull()
        }?.coerceAtLeast(0.0) ?: return null
        val hDeg = parseAngleDegrees(args[2])?.toDouble() ?: return null
        val hRad = hDeg * PI / 180.0
        val alpha = if (args.size >= 4) parseAlphaFloat(args[3]) else 1f
        return oklabToSrgb(l, c * cos(hRad), c * sin(hRad), alpha)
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

        fun linearToSrgbByte(v: Double): Int {
            val c = v.coerceIn(0.0, 1.0)
            val srgb = if (c <= 0.0031308) 12.92 * c else 1.055 * c.pow(1.0 / 2.4) - 0.055
            return (srgb * 255.0).roundToInt().coerceIn(0, 255)
        }

        return RgbaColor(
            linearToSrgbByte(linR),
            linearToSrgbByte(linG),
            linearToSrgbByte(linB),
            (alpha * 255f).roundToInt().coerceIn(0, 255)
        )
    }

    private fun parseColorMix(raw: String): RgbaColor? {
        val open = raw.indexOf('(')
        val close = raw.lastIndexOf(')')
        if (open == -1 || close <= open) return null
        val args = splitTopLevelCommas(raw.substring(open + 1, close))
        if (args.size != 3) return null
        fun parseStop(rawStop: String): Pair<RgbaColor, Float?>? {
            val parts = splitWhitespacePreservingParens(rawStop.trim())
            if (parts.isEmpty()) return null
            var pct: Float? = null
            val colParts = ArrayList<String>(parts.size)
            for (tok in parts) {
                if (tok.endsWith("%") && tok.dropLast(1).toFloatOrNull() != null && colParts.isNotEmpty()) {
                    pct = tok.dropLast(1).toFloat() / 100f
                } else {
                    colParts.add(tok)
                }
            }
            val color = parseCssColor(colParts.joinToString(" ")) ?: return null
            return color to pct
        }
        val (c1, p1Opt) = parseStop(args[1]) ?: return null
        val (c2, p2Opt) = parseStop(args[2]) ?: return null
        var w1: Float
        var w2: Float
        var alphaMult = 1f
        when {
            p1Opt != null && p2Opt != null -> {
                val sum = p1Opt + p2Opt
                if (sum <= 0f) return null
                alphaMult = if (sum < 1f) sum else 1f
                w1 = p1Opt / sum
                w2 = p2Opt / sum
            }
            p1Opt != null -> {
                w1 = p1Opt.coerceIn(0f, 1f)
                w2 = 1f - w1
            }
            p2Opt != null -> {
                w2 = p2Opt.coerceIn(0f, 1f)
                w1 = 1f - w2
            }
            else -> {
                w1 = 0.5f
                w2 = 0.5f
            }
        }
        val a1 = (c1.a / 255f) * w1
        val a2 = (c2.a / 255f) * w2
        val outA = ((a1 + a2) * alphaMult).coerceIn(0f, 1f)
        val r = if (a1 + a2 > 0f) ((c1.r * a1 + c2.r * a2) / (a1 + a2)).roundToInt().coerceIn(0, 255) else 0
        val g = if (a1 + a2 > 0f) ((c1.g * a1 + c2.g * a2) / (a1 + a2)).roundToInt().coerceIn(0, 255) else 0
        val b = if (a1 + a2 > 0f) ((c1.b * a1 + c2.b * a2) / (a1 + a2)).roundToInt().coerceIn(0, 255) else 0
        return RgbaColor(r, g, b, (outA * 255f).roundToInt().coerceIn(0, 255))
    }

    private fun parseHslColor(raw: String): RgbaColor? {
        val open = raw.indexOf('(')
        val close = raw.lastIndexOf(')')
        if (open == -1 || close <= open) return null
        val inner = raw.substring(open + 1, close).trim()
        val slashSplit = inner.split('/')
        val mainArgs = if (slashSplit.size == 2) {
            slashSplit[0].trim().split(Regex("""[\s,]+""")).filter { it.isNotEmpty() } + slashSplit[1].trim()
        } else {
            inner.split(Regex("""[\s,]+""")).filter { it.isNotEmpty() }
        }
        if (mainArgs.size < 3) return null
        val hDeg = parseAngleDegrees(mainArgs[0]) ?: return null
        val s = mainArgs[1].removeSuffix("%").toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f) ?: return null
        val l = mainArgs[2].removeSuffix("%").toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f) ?: return null
        val a = if (mainArgs.size >= 4) {
            val aStr = mainArgs[3].trim()
            if (aStr.endsWith("%")) {
                aStr.dropLast(1).toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f) ?: 1f
            } else {
                aStr.toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f
            }
        } else {
            1f
        }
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

    private fun stripComments(css: String): String = CSS_COMMENTS_REGEX.replace(css, "")

    private fun combineMediaHeaders(parent: String?, child: String?): String? {
        val p = parent?.trim()?.takeIf { it.isNotEmpty() }
        val c = child?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            p == null -> c
            c == null -> p
            else -> "$p and $c"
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
                ch == '\\' && (inSingle || inDouble) -> i++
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
                ch == '\\' && (inSingle || inDouble) -> i++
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
                ch == '\\' && (inSingle || inDouble) -> i++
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
                ch == '\\' && (inSingle || inDouble) -> i++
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
                ch == '\\' && (inSingle || inDouble) -> i++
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
                ch == '\\' && (inSingle || inDouble) -> {
                    cur.append(ch)
                    if (i + 1 < text.length) cur.append(text[++i])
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
                    cur.append(ch)
                    if (i + 1 < selector.length) cur.append(selector[++i])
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

    private fun isIdentChar(ch: Char): Boolean {
        return ch.isLetterOrDigit() || ch == '-' || ch == '_' || ch == '\\' || ch.code >= 0x80
    }

    private fun unescapeIdent(raw: String): String {
        if ('\\' !in raw) return raw
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                sb.append(raw[i + 1])
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}
