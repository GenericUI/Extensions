package com.nexustools.genericui.ext.webviewdevtools

import com.nexustools.genericui.component.shell.SplitPane
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.CssLength
import kotlin.coroutines.cancellation.CancellationException

/**
 * Hosts a page content component alongside its toggleable, dockable, and detachable
 * [WebViewDevToolsFragment] while preserving the single shared [WebViewDevToolsController]
 * across `RIGHT`, `BOTTOM`, `DETACHED_WINDOW`, and `HIDDEN` transitions.
 */
class WebViewDevToolsHost(
    val webView: WebView,
    val contentComponent: AbstractComponent = webView,
    initialDockMode: DevToolsDockMode = DevToolsDockMode.HIDDEN,
    preferredDockMode: DevToolsDockMode = DevToolsDockMode.RIGHT
) {
    val controller: WebViewDevToolsController = WebViewDevToolsController(
        webView = webView,
        initialDockMode = initialDockMode
    )

    var lastDockedMode: DevToolsDockMode = if (preferredDockMode == DevToolsDockMode.HIDDEN || preferredDockMode == DevToolsDockMode.DETACHED_WINDOW) {
        DevToolsDockMode.RIGHT
    } else {
        preferredDockMode
    }
        private set

    var dockMode: DevToolsDockMode = initialDockMode
        private set

    val hostSplitPane: SplitPane = SplitPane(
        orientation = if (initialDockMode == DevToolsDockMode.BOTTOM) Orientation.VERTICAL else Orientation.HORIZONTAL,
        dividerPosition = if (initialDockMode == DevToolsDockMode.BOTTOM) 0.60f else 0.65f
    ).apply {
        style.width = CssLength.percent(100f)
        style.height = CssLength.percent(100f)
        setFirstPane(contentComponent)
    }

    var devToolsFragment: WebViewDevToolsFragment? = null
        private set

    var detachedWindow: Window? = null
        private set

    init {
        if (initialDockMode != DevToolsDockMode.HIDDEN) {
            setDockMode(initialDockMode)
        }
    }

    val isOpen: Boolean
        get() = dockMode != DevToolsDockMode.HIDDEN

    fun open(mode: DevToolsDockMode = lastDockedMode) {
        val resolved = if (mode == DevToolsDockMode.HIDDEN) lastDockedMode else mode
        setDockMode(resolved)
    }

    fun close() {
        setDockMode(DevToolsDockMode.HIDDEN)
    }

    fun toggle() {
        if (isOpen) {
            close()
        } else {
            open(lastDockedMode)
        }
    }

    fun startElementInspect() {
        if (!isOpen) {
            open(lastDockedMode)
        }
        devToolsFragment?.selectPanel(DevToolsPanelTab.ELEMENTS)
        controller.activeTab = DevToolsPanelTab.ELEMENTS
        controller.requestInspectMode(true)
    }

    fun inspectNode(nodeId: Int) {
        if (!isOpen) {
            open(lastDockedMode)
        }
        devToolsFragment?.selectPanel(DevToolsPanelTab.ELEMENTS)
        controller.activeTab = DevToolsPanelTab.ELEMENTS
        if (nodeId > 0) {
            controller.launchAsync {
                controller.selectNode(nodeId)
            }
        }
    }

    fun openPanel(panel: DevToolsPanelTab) {
        if (!isOpen) {
            open(lastDockedMode)
        }
        devToolsFragment?.selectPanel(panel)
        controller.activeTab = panel
    }

    fun setDockMode(mode: DevToolsDockMode) {
        if (mode == DevToolsDockMode.RIGHT || mode == DevToolsDockMode.BOTTOM) {
            lastDockedMode = mode
        }

        if (mode != DevToolsDockMode.DETACHED_WINDOW) {
            closeDetachedWindowOnly()
        }

        dockMode = mode
        controller.dockMode = mode

        when (mode) {
            DevToolsDockMode.HIDDEN -> {
                hostSplitPane.setSecondPane(null)
                hostSplitPane.setFirstPane(contentComponent)
                controller.launchAsync { controller.client.hideHighlight() }
            }
            DevToolsDockMode.RIGHT -> {
                val fragment = ensureFragmentAndAttach()
                hostSplitPane.orientation = Orientation.HORIZONTAL
                hostSplitPane.dividerPosition = 0.65f
                hostSplitPane.setPanes(contentComponent, fragment)
            }
            DevToolsDockMode.BOTTOM -> {
                val fragment = ensureFragmentAndAttach()
                hostSplitPane.orientation = Orientation.VERTICAL
                hostSplitPane.dividerPosition = 0.60f
                hostSplitPane.setPanes(contentComponent, fragment)
            }
            DevToolsDockMode.DETACHED_WINDOW -> {
                val fragment = ensureFragmentAndAttach()
                hostSplitPane.setSecondPane(null)
                hostSplitPane.setFirstPane(contentComponent)
                openDetachedWindowForFragment(fragment)
            }
        }
        controller.notifyStateChanged()
    }

    fun dispose() {
        closeDetachedWindowOnly()
        hostSplitPane.setSecondPane(null)
        devToolsFragment?.onDestroy()
        devToolsFragment = null
        controller.dispose()
    }

    private fun ensureFragmentAndAttach(): WebViewDevToolsFragment {
        controller.attach()
        val existing = devToolsFragment
        if (existing != null) {
            return existing
        }
        val created = WebViewDevToolsFragment(controller) { requestedMode ->
            setDockMode(requestedMode)
        }
        devToolsFragment = created
        return created
    }

    private fun openDetachedWindowForFragment(fragment: WebViewDevToolsFragment) {
        closeDetachedWindowOnly()
        val titleUrl = webView.currentTitle?.takeIf { it.isNotBlank() }
            ?: webView.url?.takeIf { it.isNotBlank() }
            ?: "WebView"
        val win = Window(
            title = "DevTools - $titleUrl",
            initialSize = Size(920, 640)
        )
        win.setContent(fragment)
        detachedWindow = win
        val factory = hostSplitPane.resolveActiveFactory() ?: GenericUI.activeFactory
        if (factory != null && factory.supportsMultipleWindows) {
            try {
                win.show(factory)
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                println("[GenericUI DevTools] Failed to show detached DevTools window: ${t.message}")
            }
        }
    }

    private fun closeDetachedWindowOnly() {
        val win = detachedWindow ?: return
        detachedWindow = null
        val fragment = devToolsFragment
        if (fragment != null && fragment.parent === win) {
            win.removeChild(fragment)
        }
        try {
            win.close()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            println("[GenericUI DevTools] Failed to close detached DevTools window: ${t.message}")
        }
    }
}
