package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.style.css.CompiledStyleRule
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import com.nexustools.genericui.style.css.StyleSheetRegistry
import com.nexustools.genericui.style.mapper.BootstrapClassMapper

/**
 * Precompiled Bootstrap 5.3 stylesheet ([PrecompiledStyleSheet]) for `:extensions:alien`.
 *
 * Precompiled at build time from `src/commonMain/resources/styles/bootstrap.scss` by the
 * `:extensions:ui:alien:generateAlienBootstrapStyleSheet` Gradle task into typed [CompiledStyleRule]
 * tables (`AlienGeneratedBootstrapRules`) with zero raw SCSS stored at runtime.
 */
object AlienPrecompiledBootstrapStyleSheet : PrecompiledStyleSheet {

    val RESOURCE_ID: ResourceID = IAlien.BOOTSTRAP_STYLE_SHEET_ID

    val BOOTSTRAP_STYLE_SHEET_ID: ResourceID = IAlien.BOOTSTRAP_STYLE_SHEET_ID

    override val name: String = "alien-bootstrap"

    override val cssResourcePath: String = "styles/bootstrap.scss"

    override val rawCss: String = ""

    override val compiledRules: List<CompiledStyleRule>
        get() = AlienGeneratedBootstrapRules.compiledRules

    override val keyframes: Map<String, Map<String, Map<String, String>>>
        get() = AlienGeneratedBootstrapRules.keyframes

    override val styleSheet: CssStyleSheet by lazy {
        CssStyleSheet.precompiledFromCompiledRules(
            compiledRules = compiledRules,
            keyframes = keyframes,
            rawCss = ""
        )
    }

    private val KNOWN_COMPONENT_PREFIXES = setOf(
        "btn",
        "alert",
        "badge",
        "card",
        "form-control",
        "form-select",
        "form-check-input",
        "navbar",
        "modal-content",
        "popover"
    )

    init {
        ensureRegistered()
    }

    fun ensureRegistered() {
        StyleSheetRegistry.register(
            name = name,
            path = cssResourcePath,
            resourceId = RESOURCE_ID,
            sheet = this
        )
    }

    fun resolveSheetByResourceId(resourceId: ResourceID): PrecompiledStyleSheet? {
        if (resourceId.id == RESOURCE_ID.id || resourceId.name.equals("bootstrap", ignoreCase = true)) {
            ensureRegistered()
            return this
        }
        return StyleSheetRegistry.resolveByResourceId(resourceId)
    }

    fun resolveSheetByPath(path: String): PrecompiledStyleSheet? {
        if (matchesPath(this, path)) {
            ensureRegistered()
            return this
        }
        return StyleSheetRegistry.get(path)
    }

    fun matchesPath(sheet: PrecompiledStyleSheet, path: String): Boolean {
        val clean = path.trim().replace('\\', '/').removePrefix("/").lowercase()
        if (clean.isEmpty()) return false
        val sheetPath = sheet.cssResourcePath.trim().replace('\\', '/').removePrefix("/").lowercase()
        val sheetName = sheet.name.trim().lowercase()
        return clean == sheetPath ||
            clean == sheetName ||
            clean == "$sheetName.scss" ||
            clean == "$sheetName.css" ||
            (sheet === this && (clean == "bootstrap" || clean == "bootstrap.scss" || clean == "bootstrap.css" || clean == "styles/bootstrap.css"))
    }

    fun matchesResourceId(sheet: PrecompiledStyleSheet, resourceId: ResourceID): Boolean {
        if (sheet === this && (resourceId.id == RESOURCE_ID.id || resourceId.name.equals("bootstrap", ignoreCase = true))) {
            return true
        }
        val resolved = StyleSheetRegistry.resolveByResourceId(resourceId)
        if (resolved != null && (resolved === sheet || resolved.name == sheet.name)) {
            return true
        }
        return resourceId.relativePath.isNotBlank() && matchesPath(sheet, resourceId.relativePath)
    }

    fun wrapCssStyleSheet(
        cssSheet: CssStyleSheet,
        sheetName: String = "alien-inline-stylesheet",
        resourcePath: String = "styles/alien-inline.css"
    ): PrecompiledStyleSheet = object : PrecompiledStyleSheet {
        override val name: String = sheetName
        override val styleSheet: CssStyleSheet = cssSheet
        override val rawCss: String = cssSheet.sourceCssText
        override val cssResourcePath: String = resourcePath
        override val compiledRules: List<CompiledStyleRule> = cssSheet.rules.map { rule ->
            CompiledStyleRule(
                selector = rule.selector,
                declarations = rule.declarations,
                specificity = rule.specificity,
                pseudoClass = rule.pseudoClass,
                mediaMinWidthPx = rule.mediaMinWidthPx,
                mediaMaxWidthPx = rule.mediaMaxWidthPx
            )
        }
    }

    fun resolveStyleSheetForNode(
        sheet: CssStyleSheet,
        node: AlienWidgetNode,
        darkTheme: Boolean,
        viewportWidthPx: Int = 1280,
        viewportHeightPx: Int = 800
    ): ComputedStyle = sheet.resolveStyleForNode(
        node = node,
        viewportWidthPx = viewportWidthPx,
        viewportHeightPx = viewportHeightPx,
        isDarkThemeOverride = darkTheme
    )

    /**
     * Collects the complete set of Bootstrap CSS classes (both enum-mapped classes and custom classes)
     * for [node] without mutating [AlienWidgetNode.styleSnapshot].
     */
    fun collectBootstrapClassesForNode(node: AlienWidgetNode): Set<String> {
        val snapshot = node.styleSnapshot
        val classes = linkedSetOf<String>()
        classes.addAll(BootstrapClassMapper.toEnumClassSet(snapshot))
        classes.addAll(snapshot.customClasses)

        val prefix = node.componentClassPrefix.trim().lowercase()
        if (prefix in KNOWN_COMPONENT_PREFIXES) {
            classes.add(prefix)
        }

        val semanticType = snapshot.type?.takeIf { it.isSemantic }
        if (prefix == "alert" && semanticType == null && classes.none { it.startsWith("alert-") }) {
            classes.add("alert-${BootstrapType.PRIMARY.cssSuffix}")
        } else if (prefix == "badge" && semanticType != null) {
            classes.add("bg-${semanticType.cssSuffix}")
        } else if (prefix == "badge" && semanticType == null && classes.none { it.startsWith("bg-") }) {
            classes.add("bg-${BootstrapType.SECONDARY.cssSuffix}")
        }
        return classes
    }

    /**
     * Resolves the precompiled Bootstrap 5.3 [ComputedStyle] (including `:hover`, `:focus`, `:active`,
     * `:disabled`, `:checked` pseudo-class states) for [node] under [darkTheme].
     */
    fun resolveForNode(
        node: AlienWidgetNode,
        darkTheme: Boolean,
        viewportWidthPx: Int = 1280,
        viewportHeightPx: Int = 800
    ): ComputedStyle = styleSheet.resolveStyleForNode(
        node = node,
        viewportWidthPx = viewportWidthPx,
        viewportHeightPx = viewportHeightPx,
        isDarkThemeOverride = darkTheme
    )

    private fun buildAncestorChain(node: AlienWidgetNode, darkTheme: Boolean): List<Set<String>> {
        val chain = mutableListOf<Set<String>>()
        var p = node.parent
        while (p != null) {
            val tokens = linkedSetOf<String>()
            tokens.addAll(collectBootstrapClassesForNode(p))
            val tag = p.tagName.ifEmpty { "div" }.lowercase()
            tokens.add(tag)
            tokens.add("tag:$tag")
            p.attributes["id"]?.takeIf { it.isNotEmpty() }?.let { tokens.add("#$it") }
            chain.add(tokens)
            p = p.parent
        }
        val ordered = chain.reversed().toMutableList()
        ordered.add(
            0,
            setOf(
                if (darkTheme) "bs-theme-dark" else "bs-theme-light",
                "app",
                "genericui:app",
                "tag:app",
                "tag:genericui:app",
                "fragment",
                "genericui:fragment",
                "tag:fragment",
                "tag:genericui:fragment"
            )
        )
        return ordered
    }
}
