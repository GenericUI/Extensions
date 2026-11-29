package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle

/**
 * Strongly-typed resolved style snapshot for a DOM element, eliminating string-based inline round-trips
 * into [com.nexustools.genericui.ext.alien.AlienWidgetNode].
 */
data class WebResolvedElementStyle(
    val authorStyle: ComponentStyle,
    val inlineStyle: ComponentStyle,
    val mergedStyle: ComponentStyle,
    val authorComputedStyle: ComputedStyle,
    val computedStyle: ComputedStyle,
    val resolvedCustomProperties: Map<String, String>,
    val resolvedExtraProperties: Map<String, String>,
    val fontSizePx: Float
)
