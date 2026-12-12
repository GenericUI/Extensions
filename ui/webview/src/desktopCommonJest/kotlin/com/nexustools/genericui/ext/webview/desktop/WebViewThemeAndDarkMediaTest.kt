package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.ext.alien.AlienContainer
import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.style.policy.StyleEngineMode
import com.nexustools.genericui.style.theme.SystemThemeDetector
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webViewThemeAndDarkMediaSuite: JestSuiteNode = jestSuite("WebView Theme & Dark CSS Media") {
    it("resolves theme from WebViewConfig, IAlien Kotlin override, Application, and SystemThemeDetector AUTO", timeoutMs = 15_000L) {
        val prevOverride = SystemThemeDetector.overrideDetectedTheme
        GenericUI.resetForTests()
        try {
            SystemThemeDetector.overrideDetectedTheme = ThemeMode.LIGHT

            val app = Application()
            app.setThemeMode(ThemeMode.AUTO)

            val alien = AlienContainer()
            val wv = WebView()
            expect(wv.styleEngineMode).toBe(StyleEngineMode.CUSTOM)
            alien.addChild(wv)

            // 1. Inherits Application AUTO -> SystemThemeDetector LIGHT
            expect(wv.resolvedTheme).toBe(ThemeMode.LIGHT)

            // 2. Live OS dark mode flip under AUTO
            SystemThemeDetector.overrideDetectedTheme = ThemeMode.DARK
            SystemThemeDetector.notifySystemThemeChanged(ThemeMode.DARK)
            expect(wv.resolvedTheme).toBe(ThemeMode.DARK)

            // 3. Top-level Alien Kotlin themeMode overrides Application
            alien.themeMode = ThemeMode.LIGHT
            expect(wv.resolvedTheme).toBe(ThemeMode.LIGHT)

            // 4. WebViewConfig.themeMode overrides ancestor IAlien themeMode
            val forcedDark = WebView(config = WebViewConfig(themeMode = ThemeMode.DARK))
            alien.addChild(forcedDark)
            expect(forcedDark.resolvedTheme).toBe(ThemeMode.DARK)
        } finally {
            SystemThemeDetector.overrideDetectedTheme = prevOverride
            GenericUI.resetForTests()
        }
    }

    it("evaluates @media prefers-color-scheme, <style media>, and live matchMedia change events", timeoutMs = 30_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val rt = WebViewWorkerRuntime(
            initialWidth = 400,
            initialHeight = 300,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = null,
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = { err -> throw AssertionError("Unexpected JS error: $err") },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
            initialPrefersDark = false
        )
        try {
            rt.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <style>
                    #box { color: rgb(10, 20, 30); }
                    @media (prefers-color-scheme: dark) {
                      #box { color: rgb(200, 210, 220); }
                    }
                  </style>
                  <style media="(prefers-color-scheme: dark)">
                    #mediaTag { background-color: rgb(15, 25, 35); }
                  </style>
                </head>
                <body>
                  <div id="box">Box</div>
                  <div id="mediaTag">MediaTag</div>
                  <script>
                    window.__mq = window.matchMedia('(prefers-color-scheme: dark)');
                    window.__events = [];
                    window.__mq.addEventListener('change', function(e) {
                      window.__events.push('el:' + e.matches + ':' + e.media);
                    });
                    window.__mq.onchange = function(e) {
                      window.__events.push('on:' + e.matches);
                    };
                    window.__mq.addListener(function(m) {
                      window.__events.push('legacy:' + m.matches);
                    });
                  </script>
                </body>
                </html>
                """.trimIndent(),
                "https://theme.example.test/"
            )

            // Light initially
            expect(rt.evaluateJavaScript("window.__mq.matches").second).toBe("false")
            expect(rt.evaluateJavaScript("getComputedStyle(document.getElementById('box')).color").second)
                .toBe("rgb(10, 20, 30)")
            expect(rt.evaluateJavaScript("getComputedStyle(document.getElementById('mediaTag')).backgroundColor").second)
                .toBe("rgba(0, 0, 0, 0.0)")

            // Transition to dark -> fires MediaQueryList change events & updates CSS cascade
            rt.setPrefersDarkColorScheme(true)
            expect(rt.evaluateJavaScript("window.__mq.matches").second).toBe("true")
            expect(rt.evaluateJavaScript("window.__events.join('|')").second)
                .toBe("el:true:(prefers-color-scheme: dark)|on:true|legacy:true")
            expect(rt.evaluateJavaScript("getComputedStyle(document.getElementById('box')).color").second)
                .toBe("rgb(200, 210, 220)")
            expect(rt.evaluateJavaScript("getComputedStyle(document.getElementById('mediaTag')).backgroundColor").second)
                .toBe("rgb(15, 25, 35)")

            // Transition back to light -> fires MediaQueryList change events with matches=false
            rt.setPrefersDarkColorScheme(false)
            expect(rt.evaluateJavaScript("window.__mq.matches").second).toBe("false")
            expect(rt.evaluateJavaScript("getComputedStyle(document.getElementById('box')).color").second)
                .toBe("rgb(10, 20, 30)")
        } finally {
            rt.dispose()
        }
    }

    it("applies CSS color-scheme dark canvas, light-dark(), and system colors while keeping legacy light pages white", timeoutMs = 30_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val rt = WebViewWorkerRuntime(
            initialWidth = 320,
            initialHeight = 200,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = null,
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = { err -> throw AssertionError("Unexpected JS error: $err") },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
            initialPrefersDark = true
        )
        try {
            // 1. Legacy page without `color-scheme` stays light canvas (white) with black text even when OS is dark
            rt.loadHtml("<!DOCTYPE html><html><body><p id='p'>Legacy</p></body></html>", "https://legacy.test/")
            rt.renderDirtyTiles()
            val legacyCanvasPixel = rt.engine.session.rootNode.authorComputedStyle?.backgroundColor
            expect(legacyCanvasPixel?.r).toBe(255)
            expect(legacyCanvasPixel?.g).toBe(255)
            expect(legacyCanvasPixel?.b).toBe(255)
            expect(rt.evaluateJavaScript("getComputedStyle(document.getElementById('p')).color").second)
                .toBe("rgb(0, 0, 0)")

            // 2. Page opting into `color-scheme: light dark` gets dark #121212 canvas, white text, light-dark(), & CanvasText
            rt.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <style>
                    :root { color-scheme: light dark; }
                    #ld { color: light-dark(rgb(11, 22, 33), rgb(222, 233, 244)); }
                    #sys { color: CanvasText; background-color: Canvas; }
                  </style>
                </head>
                <body>
                  <p id="p2">Themed</p>
                  <div id="ld">LD</div>
                  <div id="sys">Sys</div>
                </body>
                </html>
                """.trimIndent(),
                "https://darkscheme.test/"
            )
            val darkCanvasBg = rt.engine.session.rootNode.authorComputedStyle?.backgroundColor
            expect(darkCanvasBg?.r).toBe(18)
            expect(darkCanvasBg?.g).toBe(18)
            expect(darkCanvasBg?.b).toBe(18)
            expect(rt.evaluateJavaScript("getComputedStyle(document.getElementById('p2')).color").second)
                .toBe("rgb(255, 255, 255)")
            expect(rt.evaluateJavaScript("getComputedStyle(document.getElementById('ld')).color").second)
                .toBe("rgb(222, 233, 244)")
            expect(rt.evaluateJavaScript("getComputedStyle(document.getElementById('sys')).backgroundColor").second)
                .toBe("rgb(18, 18, 18)")

            // Flipping back to light updates light-dark() and canvas back to light
            rt.setPrefersDarkColorScheme(false)
            val restoredBg = rt.engine.session.rootNode.authorComputedStyle?.backgroundColor
            expect(restoredBg?.r).toBe(255)
            expect(rt.evaluateJavaScript("getComputedStyle(document.getElementById('ld')).color").second)
                .toBe("rgb(11, 22, 33)")
        } finally {
            rt.dispose()
        }
    }
}
