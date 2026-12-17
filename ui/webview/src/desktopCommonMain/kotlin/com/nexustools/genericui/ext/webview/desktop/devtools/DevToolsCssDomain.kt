package com.nexustools.genericui.ext.webview.desktop.devtools

import com.nexustools.genericui.ext.webview.desktop.dom.WebCssStyleSheetModel
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomSelectorMatcher
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.knode.codecs.BinaryValue
import kotlin.coroutines.cancellation.CancellationException

/**
 * Implements CDP `CSS.*` commands (`enable`, `getMatchedStylesForNode`, `getComputedStyleForNode`,
 * `getInlineStylesForNode`, `setStyleTexts`, `forcePseudoState`), enabling live CSS inspection
 * and immediate re-layout/repaint edits on DOM elements and document stylesheets.
 */
internal class DevToolsCssDomain(
    private val engine: WebAlienDocumentEngine,
    private val nodeRegistry: DevToolsNodeRegistry,
    private val renderAfterMutation: () -> Unit
) {
    var enabled: Boolean = false
        private set

    fun handle(method: String, params: BinaryValue): BinaryValue = when (method) {
        "CSS.enable" -> {
            enabled = true
            BinaryValue.ofObject(emptyMap())
        }
        "CSS.disable" -> {
            enabled = false
            BinaryValue.ofObject(emptyMap())
        }
        "CSS.getMatchedStylesForNode" -> getMatchedStylesForNode(params)
        "CSS.getComputedStyleForNode" -> getComputedStyleForNode(params)
        "CSS.getInlineStylesForNode" -> getInlineStylesForNode(params)
        "CSS.setStyleTexts" -> setStyleTexts(params)
        "CSS.forcePseudoState" -> forcePseudoState(params)
        else -> BinaryValue.Null
    }

    private fun getInlineStylesForNode(params: BinaryValue): BinaryValue {
        val nodeId = params["nodeId"]?.asInt(0) ?: 0
        val el = nodeRegistry.elementForId(nodeId)
            ?: return BinaryValue.ofObject(mapOf("inlineStyle" to buildStylePayload("inline:$nodeId", emptyList())))
        return BinaryValue.ofObject(
            mapOf("inlineStyle" to buildInlineStylePayload(nodeId, el))
        )
    }

    private fun getComputedStyleForNode(params: BinaryValue): BinaryValue {
        val nodeId = params["nodeId"]?.asInt(0) ?: 0
        val el = nodeRegistry.elementForId(nodeId)
            ?: return BinaryValue.ofObject(mapOf("computedStyle" to BinaryValue.ofArray(emptyList())))
        val computed = engine.getComputedStyleMap(el)
        val entries = computed.entries.sortedBy { it.key }.map { (name, value) ->
            BinaryValue.ofObject(
                linkedMapOf(
                    "name" to BinaryValue.ofString(name),
                    "value" to BinaryValue.ofString(value)
                )
            )
        }
        return BinaryValue.ofObject(mapOf("computedStyle" to BinaryValue.ofArray(entries)))
    }

    private fun getMatchedStylesForNode(params: BinaryValue): BinaryValue {
        val nodeId = params["nodeId"]?.asInt(0) ?: 0
        val el = nodeRegistry.elementForId(nodeId)
            ?: return BinaryValue.ofObject(
                linkedMapOf(
                    "inlineStyle" to buildStylePayload("inline:$nodeId", emptyList()),
                    "matchedCSSRules" to BinaryValue.ofArray(emptyList()),
                    "pseudoStates" to BinaryValue.ofArray(emptyList())
                )
            )

        val matchedRules = ArrayList<BinaryValue>()
        for ((sheetIndex, sheet) in engine.document.styleSheets.withIndex()) {
            if (sheet.disabled) continue
            for ((ruleIndex, ruleText) in sheet.rules.withIndex()) {
                val braceIdx = ruleText.indexOf('{')
                val closeIdx = ruleText.lastIndexOf('}')
                if (braceIdx <= 0 || closeIdx <= braceIdx) continue
                val selectorText = ruleText.substring(0, braceIdx).trim()
                if (selectorText.isEmpty() || selectorText.startsWith("@")) continue
                val matches = try {
                    WebDomSelectorMatcher.matches(el, selectorText)
                } catch (t: Throwable) {
                    if (t is CancellationException || t is Error) throw t
                    false
                }
                if (!matches) continue
                val bodyText = ruleText.substring(braceIdx + 1, closeIdx)
                val decls = parseDeclarations(bodyText)
                val sheetId = "sheet:$sheetIndex"
                matchedRules.add(
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "matchingSelectors" to BinaryValue.ofArray(listOf(BinaryValue.ofInt(0))),
                            "rule" to BinaryValue.ofObject(
                                linkedMapOf(
                                    "styleSheetId" to BinaryValue.ofString(sheetId),
                                    "ruleIndex" to BinaryValue.ofInt(ruleIndex),
                                    "origin" to BinaryValue.ofString(if (sheet.href != null) "regular" else "inspector"),
                                    "selectorList" to BinaryValue.ofObject(
                                        linkedMapOf(
                                            "text" to BinaryValue.ofString(selectorText),
                                            "selectors" to BinaryValue.ofArray(
                                                listOf(BinaryValue.ofObject(mapOf("text" to BinaryValue.ofString(selectorText))))
                                            )
                                        )
                                    ),
                                    "style" to buildStylePayload("$sheetId:$ruleIndex", decls, bodyText)
                                )
                            )
                        )
                    )
                )
            }
        }

        val activePseudoStates = ArrayList<BinaryValue>()
        if (el.isHoveredState) activePseudoStates.add(BinaryValue.ofString("hover"))
        if (el.isFocusedState) activePseudoStates.add(BinaryValue.ofString("focus"))
        if (el.isActiveState) activePseudoStates.add(BinaryValue.ofString("active"))

        return BinaryValue.ofObject(
            linkedMapOf(
                "inlineStyle" to buildInlineStylePayload(nodeId, el),
                "matchedCSSRules" to BinaryValue.ofArray(matchedRules),
                "pseudoStates" to BinaryValue.ofArray(activePseudoStates)
            )
        )
    }

    private fun setStyleTexts(params: BinaryValue): BinaryValue {
        val editsVal = params["edits"]
        val edits = if (editsVal != null && editsVal.isArray) editsVal.arrayElements else emptyList()
        val updatedStyles = ArrayList<BinaryValue>()
        var mutated = false
        for (edit in edits) {
            val styleSheetId = edit["styleSheetId"]?.asString().orEmpty()
            val text = edit["text"]?.asString() ?: ""
            val nodeIdParam = edit["nodeId"]?.asInt(0) ?: 0
            if (styleSheetId.startsWith("inline:") || (styleSheetId.isEmpty() && nodeIdParam > 0)) {
                val targetNodeId = if (nodeIdParam > 0) nodeIdParam else styleSheetId.removePrefix("inline:").toIntOrNull() ?: 0
                val el = nodeRegistry.elementForId(targetNodeId)
                if (el != null) {
                    el.setCssText(text)
                    mutated = true
                    updatedStyles.add(buildInlineStylePayload(targetNodeId, el))
                }
            } else if (styleSheetId.startsWith("sheet:")) {
                val parts = styleSheetId.removePrefix("sheet:").split(':')
                val sheetIdx = parts.getOrNull(0)?.toIntOrNull()
                val ruleIdx = edit["ruleIndex"]?.asInt(-1)?.takeIf { it >= 0 } ?: parts.getOrNull(1)?.toIntOrNull()
                val sheet: WebCssStyleSheetModel? = sheetIdx?.let { engine.document.styleSheets.getOrNull(it) }
                if (sheet != null && ruleIdx != null && ruleIdx in sheet.rules.indices) {
                    val existing = sheet.rules[ruleIdx]
                    val braceIdx = existing.indexOf('{')
                    if (braceIdx > 0) {
                        val selector = existing.substring(0, braceIdx).trim()
                        val updatedRule = "$selector { $text }"
                        sheet.rules[ruleIdx] = updatedRule
                        sheet.replaceCss(sheet.rules.joinToString("\n"))
                        mutated = true
                        updatedStyles.add(buildStylePayload(styleSheetId, parseDeclarations(text), text))
                    }
                }
            }
        }
        if (mutated) {
            engine.markStyleAndDomDirty()
            renderAfterMutation()
        }
        return BinaryValue.ofObject(mapOf("styles" to BinaryValue.ofArray(updatedStyles)))
    }

    private fun forcePseudoState(params: BinaryValue): BinaryValue {
        val nodeId = params["nodeId"]?.asInt(0) ?: 0
        val el = nodeRegistry.elementForId(nodeId) ?: return BinaryValue.ofObject(emptyMap())
        val forcedVal = params["forcedPseudoClasses"]
        val forced = if (forcedVal != null && forcedVal.isArray) {
            forcedVal.arrayElements.mapNotNull { it.asString()?.lowercase()?.trim() }.toSet()
        } else {
            emptySet()
        }
        el.isHoveredState = "hover" in forced || ":hover" in forced
        el.isFocusedState = "focus" in forced || ":focus" in forced
        el.isActiveState = "active" in forced || ":active" in forced
        engine.markStyleAndDomDirty()
        renderAfterMutation()
        return BinaryValue.ofObject(emptyMap())
    }

    private fun buildInlineStylePayload(nodeId: Int, el: WebDomElement): BinaryValue {
        val cssText = el.cssText()
        val decls = parseDeclarations(cssText)
        return buildStylePayload("inline:$nodeId", decls, cssText)
    }

    private fun buildStylePayload(
        styleSheetId: String,
        decls: List<CssDecl>,
        cssText: String = decls.joinToString("; ") { "${it.name}: ${it.value}" }
    ): BinaryValue {
        val props = decls.map { decl ->
            BinaryValue.ofObject(
                linkedMapOf(
                    "name" to BinaryValue.ofString(decl.name),
                    "value" to BinaryValue.ofString(decl.value),
                    "important" to BinaryValue.ofBoolean(decl.important),
                    "text" to BinaryValue.ofString("${decl.name}: ${decl.value};")
                )
            )
        }
        return BinaryValue.ofObject(
            linkedMapOf(
                "styleSheetId" to BinaryValue.ofString(styleSheetId),
                "cssText" to BinaryValue.ofString(cssText),
                "cssProperties" to BinaryValue.ofArray(props)
            )
        )
    }

    private fun parseDeclarations(body: String): List<CssDecl> {
        if (body.isBlank()) return emptyList()
        val out = ArrayList<CssDecl>()
        for (raw in body.split(';')) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val colon = trimmed.indexOf(':')
            if (colon <= 0) continue
            val prop = trimmed.substring(0, colon).trim().lowercase()
            var value = trimmed.substring(colon + 1).trim()
            var important = false
            if (value.lowercase().endsWith("!important")) {
                important = true
                value = value.dropLast("!important".length).trim()
            }
            if (prop.isNotEmpty()) {
                out.add(CssDecl(prop, value, important))
            }
        }
        return out
    }

    private class CssDecl(
        val name: String,
        val value: String,
        val important: Boolean
    )
}
