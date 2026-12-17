package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.shell.IApplication
import com.nexustools.genericui.core.ApplicationLifecycleExtensionHook
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.wysiwyg.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.wysiwyg.res.R
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.StyleSheetRegistry
import com.nexustools.genericui.style.theme.ThemeStyleSheetRegistry

/**
 * Central entry point for `:extensions:ui:wysiwyg` stylesheet registration.
 */
object WysiwygExtension {

    const val DEFAULT_STYLE_MODULE_ID: String = "ext:wysiwyg:style"

    private var cachedDefaultStyleSheet: CssStyleSheet? = null
    private var lifecycleHookInstalled: Boolean = false

    /**
     * Returns `:extensions:ui:wysiwyg`'s build-time precompiled `style.scss` stylesheet (`R.style.style`)
     * on `:system`, or [CssStyleSheet.empty] on backends using static `<link rel="stylesheet">` (`:web`).
     */
    fun defaultStyleSheet(): CssStyleSheet {
        cachedDefaultStyleSheet?.let { return it }
        GeneratedResourceRegistry.ensureInitialized(Resources.activeTable)
        if (GenericUI.activeFactory?.backendTarget != BackendTarget.Web) {
            ensureWysiwygSystemStylesInstalled()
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
     * Ensures [defaultStyleSheet] is registered in [ThemeStyleSheetRegistry] (`"ext:wysiwyg:style"`)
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
                            ThemeStyleSheetRegistry.registerCompiledThemeStyleSheet(
                                DEFAULT_STYLE_MODULE_ID,
                                preparedSheet
                            )
                        }
                    }
                }
            )
        }
        return sheet
    }
}
