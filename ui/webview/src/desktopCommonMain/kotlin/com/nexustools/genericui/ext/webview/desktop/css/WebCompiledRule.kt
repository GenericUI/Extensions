package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssMediaQuery

/**
 * Compiled CSS style rule pairing pre-parsed [selectors] with typed [staticStyle],
 * pre-tokenized [deferredDecls], custom properties (`--*`), optional `@media` query, and Shadow DOM scope.
 */
data class WebCompiledRule(
    val selectors: List<WebCompiledSelector>,
    val staticStyle: ComponentStyle,
    val deferredDecls: List<WebDeferredVarDecl> = emptyList(),
    val customProperties: Map<String, String> = emptyMap(),
    val extraDecls: Map<String, String> = emptyMap(),
    val extraImportantProps: Set<String> = emptySet(),
    val mediaQuery: CssMediaQuery? = null,
    val originOrder: Int = 0,
    val scopeId: String? = null,
    val layerName: String? = null,
    val layerOrder: Int = Int.MAX_VALUE,
    val containerQuery: String? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WebCompiledRule) return false
        return selectors == other.selectors &&
            deferredDecls == other.deferredDecls &&
            customProperties == other.customProperties &&
            extraDecls == other.extraDecls &&
            extraImportantProps == other.extraImportantProps &&
            mediaQuery == other.mediaQuery &&
            originOrder == other.originOrder &&
            scopeId == other.scopeId &&
            layerName == other.layerName &&
            layerOrder == other.layerOrder &&
            containerQuery == other.containerQuery &&
            componentStylesEqual(staticStyle, other.staticStyle)
    }

    override fun hashCode(): Int {
        var result = selectors.hashCode()
        result = 31 * result + deferredDecls.hashCode()
        result = 31 * result + customProperties.hashCode()
        result = 31 * result + extraDecls.hashCode()
        result = 31 * result + extraImportantProps.hashCode()
        result = 31 * result + (mediaQuery?.hashCode() ?: 0)
        result = 31 * result + originOrder
        result = 31 * result + (scopeId?.hashCode() ?: 0)
        result = 31 * result + (layerName?.hashCode() ?: 0)
        result = 31 * result + layerOrder
        result = 31 * result + (containerQuery?.hashCode() ?: 0)
        result = 31 * result + staticStyle.activeBitmaskLowValue.hashCode()
        result = 31 * result + staticStyle.activeBitmaskHighValue.hashCode()
        result = 31 * result + staticStyle.activeBitmaskExtValue.hashCode()
        return result
    }
}

private fun componentStylesEqual(a: ComponentStyle, b: ComponentStyle): Boolean {
    if (a === b) return true
    return a.activeBitmaskLowValue == b.activeBitmaskLowValue &&
        a.activeBitmaskHighValue == b.activeBitmaskHighValue &&
        a.activeBitmaskExtValue == b.activeBitmaskExtValue &&
        a.importantBitmaskLowValue == b.importantBitmaskLowValue &&
        a.importantBitmaskHighValue == b.importantBitmaskHighValue &&
        a.importantBitmaskExtValue == b.importantBitmaskExtValue &&
        a.toComputedStyle() == b.toComputedStyle()
}
