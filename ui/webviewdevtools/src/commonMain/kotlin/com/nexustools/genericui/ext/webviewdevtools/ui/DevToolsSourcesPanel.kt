package com.nexustools.genericui.ext.webviewdevtools.ui

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.lazy.TreeNode
import com.nexustools.genericui.component.lazy.TreeView
import com.nexustools.genericui.component.shell.SplitPane
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.ext.webviewdevtools.DevToolsSourceEntry
import com.nexustools.genericui.ext.webviewdevtools.WebViewDevToolsController
import com.nexustools.genericui.style.css.CssLength

/**
 * Pure GenericUI DevTools Sources panel displaying page scripts and stylesheets with
 * NJS/GUIC cache status badges alongside a read-only source viewer.
 */
class DevToolsSourcesPanel(
    private val controller: WebViewDevToolsController
) : VStack(gapPx = 6) {

    var selectedScriptId: String? = null
        private set

    val refreshButton = Button(text = "Refresh Sources", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)
    val cacheBadge = Badge(text = "CACHE: -", type = BootstrapType.INFO)
    val sourceTitleLabel = Text(text = "Select a script or stylesheet")

    val resourceTree = TreeView<DevToolsSourceEntry>().apply {
        style.width = CssLength.percent(100f)
        style.height = CssLength.percent(100f)
    }

    val sourceViewer = TextField(multilineMode = true, placeholder = "Source text...").apply {
        isReadOnly = true
        style.width = CssLength.percent(100f)
        style.height = CssLength.percent(100f)
    }

    private val splitPane = SplitPane(
        orientation = Orientation.HORIZONTAL,
        dividerPosition = 0.34f
    ).apply {
        style.width = CssLength.percent(100f)
        style.flexGrow = 1f
        setPanes(resourceTree, sourceViewer)
    }

    init {
        style.width = CssLength.percent(100f)
        style.height = CssLength.percent(100f)

        addChild(
            HStack(gapPx = 8).apply {
                addChild(refreshButton)
                addChild(cacheBadge)
                addChild(sourceTitleLabel)
            }
        )
        addChild(splitPane)

        refreshButton.setOnClick {
            controller.launchAsync { controller.refreshSources() }
        }

        resourceTree.onNodeSelected = { node ->
            val src = node.data
            if (src != null) {
                selectedScriptId = src.scriptId
                controller.launchAsync { controller.loadSourceText(src.scriptId) }
                renderSelectedSource()
            }
        }
    }

    fun render() {
        controller.withUiRenderLock {
            val entries = controller.snapshotSources()
            val roots = entries.map { entry ->
                TreeNode(
                    id = entry.scriptId,
                    label = "[${entry.sourceType}] ${entry.url.ifBlank { entry.scriptId }}",
                    data = entry
                )
            }
            resourceTree.setRootNodes(roots)
            if (selectedScriptId == null && entries.isNotEmpty()) {
                selectedScriptId = entries.first().scriptId
                controller.launchAsync { controller.loadSourceText(entries.first().scriptId) }
            }
            renderSelectedSource()
        }
    }

    private fun renderSelectedSource() {
        controller.withUiRenderLock {
            val src = selectedScriptId?.let { controller.snapshotSource(it) }
            if (src == null) {
                cacheBadge.text = "CACHE: -"
                sourceTitleLabel.text = "No source selected"
                sourceViewer.value = ""
                return@withUiRenderLock
            }
            cacheBadge.text = src.cacheStatus
            sourceTitleLabel.text = "${src.sourceType}: ${src.url}"
            sourceViewer.value = src.sourceText
        }
    }
}
