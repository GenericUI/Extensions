package com.nexustools.genericui.ext.webview

import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.style.ThemeScope
import com.nexustools.genericui.style.theme.SystemThemeDetector

/**
 * Resolves the effective [ThemeMode] (`DARK` or `LIGHT`) for a [WebView] purely from Kotlin
 * configuration and component-tree overrides:
 * 1. Explicit [WebViewConfig.themeMode] override if non-null,
 * 2. Containing ancestor [ThemeScope] override (`ThemeScope.themeMode`),
 * 3. Active GenericUI [Application] theme (`getResolvedTheme()`),
 * 4. [GenericUI.defaultThemeMode] resolved through [SystemThemeDetector] (supporting [ThemeMode.AUTO]).
 */
object WebViewThemeResolver {

    fun resolveTheme(
        component: AbstractComponent? = null,
        configMode: ThemeMode? = null
    ): ThemeMode {
        if (configMode != null) {
            return normalizeResolved(SystemThemeDetector.resolveTheme(configMode))
        }
        var cur: AbstractComponent? = component
        while (cur != null) {
            val scopeTheme = (cur as? ThemeScope)?.themeMode
            if (scopeTheme != null) {
                return normalizeResolved(SystemThemeDetector.resolveTheme(scopeTheme))
            }
            cur = cur.parent
        }
        val app = Application.current
        val resolved = if (app != null) {
            app.getResolvedTheme()
        } else {
            SystemThemeDetector.resolveTheme(GenericUI.defaultThemeMode)
        }
        return normalizeResolved(resolved)
    }

    fun isDark(
        component: AbstractComponent? = null,
        configMode: ThemeMode? = null
    ): Boolean = resolveTheme(component, configMode) == ThemeMode.DARK

    private fun normalizeResolved(mode: ThemeMode): ThemeMode =
        if (mode == ThemeMode.DARK) ThemeMode.DARK else ThemeMode.LIGHT
}
