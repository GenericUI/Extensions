package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.ext.aichat.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.aichat.res.R
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.style.css.CompiledStyleRule
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import com.nexustools.genericui.style.css.StyleSheetRegistry
import com.nexustools.genericui.style.sass.CssDeclarationApplyUtil
import com.nexustools.genericui.style.sass.SassCompiler

/**
 * Fallback compiled stylesheet ([PrecompiledStyleSheet]) for `:extensions:ui:aichat` when
 * `:system`'s build-time `ExtUiAichatStyleBlinkStyleSheet` is not on the classpath (for example
 * in standalone `:extensions:ui:aichat` Jest runs).
 */
internal object AiChatPrecompiledStyleSheet : PrecompiledStyleSheet {

    val RESOURCE_ID: ResourceID = R.style.style

    override val name: String = "style"

    override val sourcePath: String
        get() = R.style.style.canonicalRelativePath

    override val cssResourcePath: String
        get() = R.style.style.canonicalRelativePath

    // BEGIN_PRECOMPILED_AICHAT_SCSS
    const val STYLE_SCSS_SOURCE: String = """
// Theme-independent default styling for `:extensions:ui:aichat`.
// Consumer theme overrides live separately in the raw theme stylesheet template.

.ai-chat-container {
    padding: 8px;
}

.ai-chat-message-view {
    padding: 16px;
    margin: 8px;
    border-radius: 8px;
    border: 1px solid rgba(148, 163, 184, 0.35);
}

.ai-chat-message-view.ai-message-role-user {
    border-color: rgba(59, 130, 246, 0.48);
}

.ai-chat-message-view.ai-message-role-assistant {
    border-color: rgba(14, 165, 233, 0.48);
}

.ai-chat-message-view.ai-message-role-tool {
    border-color: rgba(34, 197, 94, 0.48);
}

.ai-chat-message-view.ai-message-role-system {
    border-color: rgba(148, 163, 184, 0.48);
}

.ai-tool-call-card {
    padding: 8px;
    margin: 4px;
    border-radius: 6px;
    border: 1px solid rgba(148, 163, 184, 0.35);
}

.ai-tool-call-card.ai-tool-status-completed {
    border-color: rgba(34, 197, 94, 0.55);
}

.ai-tool-call-card.ai-tool-status-failed {
    border-color: rgba(239, 68, 68, 0.55);
}

.ai-tool-call-card.ai-tool-status-running {
    border-color: rgba(14, 165, 233, 0.55);
}

.ai-tool-call-card.ai-tool-status-cancelled {
    border-color: rgba(245, 158, 11, 0.55);
}

.ai-tool-call-card.ai-tool-status-pending {
    border-color: rgba(148, 163, 184, 0.45);
}

.ai-reasoning-accordion {
    padding: 8px;
    margin: 4px;
    border-radius: 6px;
    border: 1px solid rgba(148, 163, 184, 0.35);
}

.ai-reasoning-header {
    font-weight: 500;
    cursor: pointer;
}

.ai-chat-markdown-prose {
    white-space: normal;
}

.ai-chat-code-block {
    padding: 8px;
    margin: 4px 0;
    border-radius: 6px;
    border: 1px solid rgba(148, 163, 184, 0.35);
}

.ai-chat-code-language {
    font-family: monospace;
    font-size: 12px;
    opacity: 0.75;
    margin-bottom: 4px;
}

.ai-chat-monospace-code {
    font-family: monospace;
    font-size: 13px;
    white-space: pre-wrap;
    overflow: auto;
    margin: 0;
}

.ai-reasoning-controls {
    display: flex;
    align-items: center;
    gap: 6px;
}

.ai-tool-arg-pills {
    display: flex;
    flex-wrap: wrap;
    gap: 4px;
}

.ai-tool-arg-pill {
    font-family: monospace;
    font-size: 12px;
}

.ai-tool-preview-image {
    border-radius: 6px;
    margin-top: 4px;
}

.ai-chat-unconfigured-banner {
    padding: 8px;
    border-radius: 6px;
}

.ai-provider-setup-panel {
    padding: 8px;
}
"""
    // END_PRECOMPILED_AICHAT_SCSS

    private val compiledSheet: CssStyleSheet by lazy {
        SassCompiler.compileToStyleSheet(STYLE_SCSS_SOURCE)
    }

    override val rawCss: String by lazy {
        SassCompiler.compileToCss(STYLE_SCSS_SOURCE)
    }

    override val compiledRules: List<CompiledStyleRule> by lazy {
        compiledSheet.rules.map { rule ->
            CompiledStyleRule(
                selector = rule.selector,
                style = rule.compiledStyle ?: CssDeclarationApplyUtil.fromDeclarations(rule.declarations, isDarkTheme = false),
                declarations = rule.declarations,
                specificity = rule.specificity,
                pseudoClass = rule.pseudoClass,
                mediaMinWidthPx = rule.mediaMinWidthPx,
                mediaMaxWidthPx = rule.mediaMaxWidthPx,
                backendMask = rule.backendMask
            )
        }
    }

    override val keyframes: Map<String, Map<String, Map<String, String>>> by lazy {
        compiledSheet.keyframes
    }

    override val styleSheet: CssStyleSheet
        get() = compiledSheet

    fun ensureRegistered() {
        GeneratedResourceRegistry.ensureInitialized(Resources.activeTable)
        Resources.activeTable.registerStyleSheet(R.style.style, this)
        StyleSheetRegistry.register(
            name = name,
            path = R.style.style.canonicalRelativePath,
            resourceId = R.style.style,
            sheet = this
        )
    }
}
