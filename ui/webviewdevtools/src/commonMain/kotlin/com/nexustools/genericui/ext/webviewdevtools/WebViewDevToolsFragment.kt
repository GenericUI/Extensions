package com.nexustools.genericui.ext.webviewdevtools

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.tabs.TabContainer
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.ext.webviewdevtools.ui.DevToolsApplicationPanel
import com.nexustools.genericui.ext.webviewdevtools.ui.DevToolsConsolePanel
import com.nexustools.genericui.ext.webviewdevtools.ui.DevToolsElementsPanel
import com.nexustools.genericui.ext.webviewdevtools.ui.DevToolsNetworkPanel
import com.nexustools.genericui.ext.webviewdevtools.ui.DevToolsPerformancePanel
import com.nexustools.genericui.ext.webviewdevtools.ui.DevToolsSourcesPanel
import com.nexustools.genericui.style.css.CssLength

/**
 * Pure GenericUI DevTools fragment containing the inspector toolbar (`Inspect`, dock placement
 * menu, close button) and the 6 panel [TabContainer] (`Elements`, `Console`, `Network`,
 * `Sources`, `Application`, `Performance`).
 */
class WebViewDevToolsFragment(
    val controller: WebViewDevToolsController,
    private val onDockModeRequested: (DevToolsDockMode) -> Unit = {}
) : Fragment() {

    val inspectButton = Button(text = "Inspect", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)
    val dockDropdown = DropdownButton(label = "Dock").apply {
        setItems(
            listOf(
                DevToolsDockMode.RIGHT.name to "Dock Right",
                DevToolsDockMode.BOTTOM.name to "Dock Bottom",
                DevToolsDockMode.DETACHED_WINDOW.name to "Undock into Window",
                DevToolsDockMode.HIDDEN.name to "Close DevTools"
            )
        )
    }
    val closeButton = Button(text = "X", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)

    val elementsPanel = DevToolsElementsPanel(controller)
    val consolePanel = DevToolsConsolePanel(controller)
    val networkPanel = DevToolsNetworkPanel(controller)
    val sourcesPanel = DevToolsSourcesPanel(controller)
    val applicationPanel = DevToolsApplicationPanel(controller)
    val performancePanel = DevToolsPerformancePanel(controller)

    val tabContainer = TabContainer(fadeTransition = false).apply {
        style.width = CssLength.percent(100f)
        style.flexGrow = 1f
        addTab(DevToolsPanelTab.ELEMENTS.title, elementsPanel, id = DevToolsPanelTab.ELEMENTS.name)
        addTab(DevToolsPanelTab.CONSOLE.title, consolePanel, id = DevToolsPanelTab.CONSOLE.name)
        addTab(DevToolsPanelTab.NETWORK.title, networkPanel, id = DevToolsPanelTab.NETWORK.name)
        addTab(DevToolsPanelTab.SOURCES.title, sourcesPanel, id = DevToolsPanelTab.SOURCES.name)
        addTab(DevToolsPanelTab.APPLICATION.title, applicationPanel, id = DevToolsPanelTab.APPLICATION.name)
        addTab(DevToolsPanelTab.PERFORMANCE.title, performancePanel, id = DevToolsPanelTab.PERFORMANCE.name)
    }

    private val controllerListener: () -> Unit = {
        renderAll()
    }

    init {
        addClass("webview-devtools-fragment")
        style.width = CssLength.percent(100f)
        style.height = CssLength.percent(100f)

        val toolbar = HStack(gapPx = 6).apply {
            style.width = CssLength.percent(100f)
            addChild(inspectButton)
            addChild(dockDropdown)
            addChild(closeButton)
        }
        addChild(toolbar)
        addChild(tabContainer)

        inspectButton.setOnClick {
            val next = !controller.inspectModeEnabled
            controller.launchAsync { controller.setInspectMode(next) }
        }

        dockDropdown.onItemSelected = { modeName ->
            val mode = DevToolsDockMode.entries.firstOrNull { it.name == modeName }
            if (mode != null) {
                onDockModeRequested(mode)
            }
        }

        closeButton.setOnClick {
            onDockModeRequested(DevToolsDockMode.HIDDEN)
        }

        tabContainer.onTabSelected = { idx ->
            val tab = DevToolsPanelTab.entries.getOrNull(idx) ?: DevToolsPanelTab.ELEMENTS
            controller.activeTab = tab
            controller.launchAsync {
                when (tab) {
                    DevToolsPanelTab.ELEMENTS -> controller.refreshDom()
                    DevToolsPanelTab.NETWORK -> controller.refreshNetwork()
                    DevToolsPanelTab.SOURCES -> controller.refreshSources()
                    DevToolsPanelTab.APPLICATION -> controller.refreshStorage()
                    DevToolsPanelTab.PERFORMANCE -> controller.refreshPerformance()
                    DevToolsPanelTab.CONSOLE -> {}
                }
            }
        }

        controller.addChangeListener(controllerListener)
        renderAll()
    }

    fun selectPanel(panel: DevToolsPanelTab) {
        controller.activeTab = panel
        val idx = DevToolsPanelTab.entries.indexOf(panel)
        if (idx >= 0 && tabContainer.selectedIndex != idx) {
            tabContainer.selectedIndex = idx
        }
    }

    fun renderAll() {
        controller.withUiRenderLock {
            inspectButton.bootstrap.type = if (controller.inspectModeEnabled) {
                BootstrapType.PRIMARY
            } else {
                BootstrapType.SECONDARY
            }
            val expectedIdx = DevToolsPanelTab.entries.indexOf(controller.activeTab)
            if (expectedIdx >= 0 && tabContainer.selectedIndex != expectedIdx) {
                tabContainer.selectedIndex = expectedIdx
            }
            elementsPanel.render()
            consolePanel.render()
            networkPanel.render()
            sourcesPanel.render()
            applicationPanel.render()
            performancePanel.render()
        }
    }

    override fun onDestroy() {
        controller.removeChangeListener(controllerListener)
        super.onDestroy()
    }
}
