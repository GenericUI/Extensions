package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.component.shell.IApplication
import com.nexustools.genericui.core.ApplicationLifecycleExtensionHook
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.overlay.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.overlay.res.R
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.StyleSheetRegistry
import com.nexustools.genericui.style.theme.ThemeStyleSheetRegistry

/**
 * Central entry point for `:extensions:ui:overlay`, exposing the global [elementRegistry],
 * default theme accent color ([defaultThemeColorHex]), theme-independent stylesheet
 * registration (`style.scss`), and pure [Overlay] factory helper.
 */
object OverlayExtension {

    const val DEFAULT_STYLE_MODULE_ID: String = "ext:overlay:style"

    private var cachedDefaultStyleSheet: CssStyleSheet? = null
    private var lifecycleHookInstalled: Boolean = false

    /**
     * Optional reference to the active [IApplication] used to inherit [IApplication.getThemeColor]
     * when no explicit `themeColorHex` is set on [OverlayHost] or [AbstractOverlay].
     */
    var activeApplication: IApplication? = null

    /**
     * Default primary theme accent color used by overlay components when no explicit
     * `themeColorHex` is set on [OverlayHost], [AbstractOverlay], or [activeApplication].
     */
    var defaultThemeColorHex: String = "#0d6efd"

    /**
     * Resolves the effective default theme color hex from [activeApplication] or [defaultThemeColorHex].
     */
    fun effectiveDefaultThemeColorHex(application: IApplication? = activeApplication): String =
        application?.getThemeColor()?.takeIf { it.isNotBlank() } ?: defaultThemeColorHex

    /**
     * Global registry of custom [OverlayElementFactory] instances.
     */
    val elementRegistry: OverlayElementRegistry = OverlayElementRegistry()

    /**
     * Returns `:extensions:ui:overlay`'s build-time precompiled `style.scss` stylesheet (`R.style.style`)
     * on `:system`, or [CssStyleSheet.empty] on backends using static `<link rel="stylesheet">` (`:web`).
     */
    fun defaultStyleSheet(): CssStyleSheet {
        cachedDefaultStyleSheet?.let { return it }
        GeneratedResourceRegistry.ensureInitialized(Resources.activeTable)
        if (GenericUI.activeFactory?.backendTarget != BackendTarget.Web) {
            OverlayPrecompiledStyleSheet.ensureRegistered()
        }
        val precompiled = StyleSheetRegistry.resolveByResourceId(R.style.style)
            ?: StyleSheetRegistry.resolveByPath(R.style.style.canonicalRelativePath)
            ?: Resources.activeTable.getStyleSheet(R.style.style)
        val resolved = precompiled?.styleSheet ?: CssStyleSheet.empty()
        if (resolved.rules.isNotEmpty() || resolved.keyframes.isNotEmpty()) {
            cachedDefaultStyleSheet = resolved
        }
        return resolved
    }

    /**
     * Ensures [defaultStyleSheet] is registered in [ThemeStyleSheetRegistry] (`"ext:overlay:style"`)
     * on `:system` targets while leaving `:web` reliant on static `<link rel="stylesheet">` order.
     */
    fun ensureStyleSheetRegistered(): CssStyleSheet {
        val sheet = defaultStyleSheet()
        val isWeb = GenericUI.activeFactory?.backendTarget == BackendTarget.Web
        if (!isWeb && (sheet.rules.isNotEmpty() || sheet.keyframes.isNotEmpty()) &&
            ThemeStyleSheetRegistry.getCompiledThemeEntries().none { it.first == DEFAULT_STYLE_MODULE_ID }
        ) {
            ThemeStyleSheetRegistry.registerCompiledThemeStyleSheet(DEFAULT_STYLE_MODULE_ID, sheet)
        }
        if (!lifecycleHookInstalled) {
            lifecycleHookInstalled = true
            GenericUiExtensionRegistry.registerLifecycleHook(
                object : ApplicationLifecycleExtensionHook {
                    override fun onAppPrepared(app: IApplication, descriptor: GenericUiAppDescriptor) {
                        if (GenericUI.activeFactory?.backendTarget == BackendTarget.Web) {
                            ThemeStyleSheetRegistry.unregisterCompiledThemeStyleSheet(DEFAULT_STYLE_MODULE_ID)
                            return
                        }
                        val preparedSheet = defaultStyleSheet()
                        if ((preparedSheet.rules.isNotEmpty() || preparedSheet.keyframes.isNotEmpty()) &&
                            ThemeStyleSheetRegistry.getCompiledThemeEntries().none { it.first == DEFAULT_STYLE_MODULE_ID }
                        ) {
                            ThemeStyleSheetRegistry.registerCompiledThemeStyleSheet(DEFAULT_STYLE_MODULE_ID, preparedSheet)
                        }
                    }
                }
            )
        }
        return sheet
    }

    /**
     * Creates a pure, background-free [Overlay] and optionally attaches it to [host].
     */
    fun createOverlay(
        tagName: String = "genericui:overlay",
        classPrefix: String = "gui-overlay overlay-fading-root",
        autoHideSpec: AutoHideSpec = AutoHideSpec(),
        host: OverlayHost? = null
    ): Overlay = Overlay(tagName, classPrefix, autoHideSpec).also { overlay ->
        host?.attachOverlay(overlay)
    }
}
