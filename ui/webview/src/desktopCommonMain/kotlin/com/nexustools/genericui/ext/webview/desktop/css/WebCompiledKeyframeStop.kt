package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.style.css.ComponentStyle

/**
 * Single typed keyframe stop within a [WebCompiledKeyframe].
 */
data class WebCompiledKeyframeStop(
    val offsetFraction: Float,
    val staticStyle: ComponentStyle,
    val deferredDecls: List<WebDeferredVarDecl> = emptyList(),
    val extraDecls: Map<String, String> = emptyMap()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WebCompiledKeyframeStop) return false
        return offsetFraction == other.offsetFraction &&
            deferredDecls == other.deferredDecls &&
            extraDecls == other.extraDecls &&
            staticStyle.activeBitmaskLowValue == other.staticStyle.activeBitmaskLowValue &&
            staticStyle.activeBitmaskHighValue == other.staticStyle.activeBitmaskHighValue &&
            staticStyle.activeBitmaskExtValue == other.staticStyle.activeBitmaskExtValue &&
            staticStyle.importantBitmaskLowValue == other.staticStyle.importantBitmaskLowValue &&
            staticStyle.importantBitmaskHighValue == other.staticStyle.importantBitmaskHighValue &&
            staticStyle.importantBitmaskExtValue == other.staticStyle.importantBitmaskExtValue &&
            staticStyle.toComputedStyle() == other.staticStyle.toComputedStyle()
    }

    override fun hashCode(): Int {
        var result = offsetFraction.hashCode()
        result = 31 * result + deferredDecls.hashCode()
        result = 31 * result + extraDecls.hashCode()
        result = 31 * result + staticStyle.activeBitmaskLowValue.hashCode()
        return result
    }
}
