package com.nexustools.genericui.ext.webviewdevtools

/**
 * Snapshot of a matched CSS rule (or inline style block) for the inspected element.
 */
data class DevToolsStyleRuleSnapshot(
    val styleSheetId: String,
    val ruleIndex: Int = -1,
    val selectorText: String,
    val origin: String,
    val cssText: String,
    val properties: List<Pair<String, String>> = emptyList()
)
