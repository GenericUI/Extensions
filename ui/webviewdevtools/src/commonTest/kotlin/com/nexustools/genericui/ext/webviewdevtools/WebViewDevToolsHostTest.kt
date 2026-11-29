package com.nexustools.genericui.ext.webviewdevtools

import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webViewDevToolsHostTest = jestSuite("WebViewDevToolsHost & Controller Dock Lifecycle") {
    test("dock right, dock bottom, detach window, and redock preserve console and network history") {
        val webView = WebView(
            initialUrl = "about:blank",
            config = WebViewConfig(enableDevTools = true)
        )
        val host = WebViewDevToolsHost(
            webView = webView,
            initialDockMode = DevToolsDockMode.HIDDEN,
            preferredDockMode = DevToolsDockMode.RIGHT
        )

        expect(host.isOpen).toBe(false)
        expect(host.dockMode).toBe(DevToolsDockMode.HIDDEN)
        expect(host.hostSplitPane.firstPane === webView).toBe(true)
        expect(host.hostSplitPane.secondPane == null).toBe(true)

        // Open docked right
        host.open(DevToolsDockMode.RIGHT)
        expect(host.isOpen).toBe(true)
        expect(host.dockMode).toBe(DevToolsDockMode.RIGHT)
        expect(host.hostSplitPane.orientation).toBe(Orientation.HORIZONTAL)
        expect(host.hostSplitPane.secondPane === host.devToolsFragment).toBe(true)

        // Populate retained console & network history
        host.controller.recordConsole("log", "retained-console-msg", "app.js", 12)
        host.controller.networkEntries.add(
            DevToolsNetworkEntry(
                requestId = "req-1",
                url = "https://example.test/api/data",
                method = "GET",
                status = 200,
                statusText = "OK",
                resourceType = "Fetch"
            )
        )

        // Switch to bottom dock
        host.setDockMode(DevToolsDockMode.BOTTOM)
        expect(host.dockMode).toBe(DevToolsDockMode.BOTTOM)
        expect(host.hostSplitPane.orientation).toBe(Orientation.VERTICAL)
        expect(host.hostSplitPane.secondPane === host.devToolsFragment).toBe(true)
        expect(host.controller.consoleEntries.size).toBe(1)
        expect(host.controller.networkEntries.size).toBe(1)

        // Undock to separate Window (falls back gracefully when no NativeFactory is bound)
        host.setDockMode(DevToolsDockMode.DETACHED_WINDOW)
        expect(host.dockMode).toBe(DevToolsDockMode.DETACHED_WINDOW)
        expect(host.detachedWindow != null).toBe(true)
        expect(host.hostSplitPane.secondPane == null).toBe(true)
        expect(host.detachedWindow?.getContent() === host.devToolsFragment).toBe(true)
        expect(host.controller.consoleEntries.size).toBe(1)
        expect(host.controller.networkEntries.size).toBe(1)

        // Re-dock back to right without losing history or controller identity
        val originalController = host.controller
        host.setDockMode(DevToolsDockMode.RIGHT)
        expect(host.dockMode).toBe(DevToolsDockMode.RIGHT)
        expect(host.detachedWindow == null).toBe(true)
        expect(host.controller === originalController).toBe(true)
        expect(host.controller.consoleEntries.first().message).toBe("retained-console-msg")
        expect(host.controller.networkEntries.first().url).toBe("https://example.test/api/data")

        // Closing and disposing cleans up cleanly
        host.close()
        expect(host.isOpen).toBe(false)
        expect(host.hostSplitPane.secondPane == null).toBe(true)
        host.dispose()
        webView.dispose()
    }

    test("startElementInspect opens Elements panel and enables inspect mode") {
        val webView = WebView(initialUrl = "about:blank", config = WebViewConfig(enableDevTools = true))
        val host = WebViewDevToolsHost(webView = webView)

        host.startElementInspect()
        expect(host.isOpen).toBe(true)
        expect(host.controller.activeTab).toBe(DevToolsPanelTab.ELEMENTS)
        expect(host.controller.inspectModeEnabled).toBe(true)
        expect(host.devToolsFragment?.tabContainer?.selectedIndex).toBe(0)

        host.openPanel(DevToolsPanelTab.CONSOLE)
        expect(host.controller.activeTab).toBe(DevToolsPanelTab.CONSOLE)
        expect(host.devToolsFragment?.tabContainer?.selectedIndex).toBe(1)

        host.dispose()
        webView.dispose()
    }
}
