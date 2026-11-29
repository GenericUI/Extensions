package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.shell.IApplication
import com.nexustools.genericui.core.ApplicationLifecycleExtensionHook
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.ext.wysiwyg.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.wysiwyg.res.R
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.sass.SassCompiler
import com.nexustools.genericui.style.theme.ThemeStyleSheetRegistry

/**
 * Central entry point for `:extensions:ui:wysiwyg` stylesheet compilation and lifecycle registration.
 */
object WysiwygExtension {

    const val DEFAULT_STYLE_MODULE_ID: String = "ext:wysiwyg:style"

    private var cachedDefaultStyleSheet: CssStyleSheet? = null
    private var lifecycleHookInstalled: Boolean = false

    /**
     * Lazily compiles and caches `:extensions:ui:wysiwyg`'s theme-independent `style.scss`
     * stylesheet (`R.style.style`). Never compiles `theme.scss`.
     */
    fun defaultStyleSheet(): CssStyleSheet {
        cachedDefaultStyleSheet?.let { return it }
        GeneratedResourceRegistry.ensureInitialized()
        val rawScss = Resources.getRawText(R.style.style).orEmpty()
        return SassCompiler.compileToStyleSheet(rawScss).also { sheet ->
            cachedDefaultStyleSheet = sheet
        }
    }

    /**
     * Registers [defaultStyleSheet] with [ThemeStyleSheetRegistry] (`"ext:wysiwyg:style"`) and
     * installs an application lifecycle hook so consumer apps receive base WYSIWYG styles and
     * caret `@keyframes` automatically.
     */
    fun ensureStyleSheetRegistered(): CssStyleSheet {
        val sheet = defaultStyleSheet()
        if (ThemeStyleSheetRegistry.getCompiledThemeEntries().none { it.first == DEFAULT_STYLE_MODULE_ID }) {
            ThemeStyleSheetRegistry.registerCompiledThemeStyleSheet(DEFAULT_STYLE_MODULE_ID, sheet)
        }
        if (!lifecycleHookInstalled) {
            lifecycleHookInstalled = true
            GenericUiExtensionRegistry.registerLifecycleHook(
                object : ApplicationLifecycleExtensionHook {
                    override fun onAppPrepared(app: IApplication, descriptor: GenericUiAppDescriptor) {
                        if (ThemeStyleSheetRegistry.getCompiledThemeEntries().none { it.first == DEFAULT_STYLE_MODULE_ID }) {
                            ThemeStyleSheetRegistry.registerCompiledThemeStyleSheet(
                                DEFAULT_STYLE_MODULE_ID,
                                defaultStyleSheet()
                            )
                        }
                    }
                }
            )
        }
        return sheet
    }
}
