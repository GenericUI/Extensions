package com.nexustools.genericui.ext.webviewdevtools.ui

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.content.Table
import com.nexustools.genericui.component.content.TableCell
import com.nexustools.genericui.component.content.TableColumn
import com.nexustools.genericui.component.content.TableRow
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.lazy.TreeNode
import com.nexustools.genericui.component.lazy.TreeView
import com.nexustools.genericui.component.shell.SplitPane
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.ext.webviewdevtools.DevToolsDomNodeSnapshot
import com.nexustools.genericui.ext.webviewdevtools.WebViewDevToolsController
import com.nexustools.genericui.style.css.CssLength

/**
 * Pure GenericUI DevTools Elements inspector: live DOM [TreeView], pseudo-state toggles,
 * inline style live editor, matched CSS rules, computed styles [Table], and box-model summary.
 */
class DevToolsElementsPanel(
    private val controller: WebViewDevToolsController
) : VStack(gapPx = 6) {

    val domTreeView: TreeView<DevToolsDomNodeSnapshot> = TreeView<DevToolsDomNodeSnapshot>().apply {
        style.width = CssLength.percent(100f)
        style.height = CssLength.percent(100f)
    }

    val hoverPseudoCheck = CheckBox(label = ":hover", checked = false)
    val focusPseudoCheck = CheckBox(label = ":focus", checked = false)
    val activePseudoCheck = CheckBox(label = ":active", checked = false)

    val inlineStyleField = TextField(placeholder = "color: red; padding: 8px")
    val applyStyleButton = Button(text = "Apply", type = BootstrapType.PRIMARY, size = BootstrapSize.SM)
    val refreshDomButton = Button(text = "Refresh DOM", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)

    val boxModelSummary = Text(text = "Box Model: 0 x 0")
    val matchedRulesContainer = VStack(gapPx = 4)
    val computedStylesTable = Table().apply {
        setColumns(
            listOf(
                TableColumn(id = "prop", headerText = "Property"),
                TableColumn(id = "val", headerText = "Computed Value")
            )
        )
    }

    private val inspectorScroll = ScrollView().apply {
        val inner = VStack(gapPx = 8).apply {
            addChild(
                HStack(gapPx = 6).apply {
                    addChild(Badge(text = "Force State", type = BootstrapType.SECONDARY))
                    addChild(hoverPseudoCheck)
                    addChild(focusPseudoCheck)
                    addChild(activePseudoCheck)
                }
            )
            addChild(
                HStack(gapPx = 6).apply {
                    inlineStyleField.style.flexGrow = 1f
                    addChild(inlineStyleField)
                    addChild(applyStyleButton)
                }
            )
            addChild(boxModelSummary)
            addChild(Text(text = "Matched Rules"))
            addChild(matchedRulesContainer)
            addChild(Text(text = "Computed Styles"))
            addChild(computedStylesTable)
        }
        addChild(inner)
    }

    private val splitPane = SplitPane(
        orientation = Orientation.HORIZONTAL,
        dividerPosition = 0.55f
    ).apply {
        style.width = CssLength.percent(100f)
        style.flexGrow = 1f
        setPanes(domTreeView, inspectorScroll)
    }

    init {
        style.width = CssLength.percent(100f)
        style.height = CssLength.percent(100f)

        addChild(
            HStack(gapPx = 6).apply {
                addChild(refreshDomButton)
            }
        )
        addChild(splitPane)

        domTreeView.onNodeSelected = { treeNode ->
            val snap = treeNode.data
            if (snap != null && snap.nodeId != controller.selectedNodeId) {
                controller.launchAsync {
                    controller.selectNode(snap.nodeId)
                }
            }
        }

        refreshDomButton.setOnClick {
            controller.launchAsync { controller.refreshDom() }
        }

        applyStyleButton.setOnClick {
            val nid = controller.selectedNodeId
            if (nid > 0) {
                controller.launchAsync {
                    controller.applyInlineStyleEdit(nid, inlineStyleField.value)
                }
            }
        }

        inlineStyleField.onSubmit = { submitted ->
            val nid = controller.selectedNodeId
            if (nid > 0) {
                controller.launchAsync {
                    controller.applyInlineStyleEdit(nid, submitted)
                }
            }
        }

        val pseudoChanged: (Boolean) -> Unit = {
            val nid = controller.selectedNodeId
            if (nid > 0) {
                val forced = buildList {
                    if (hoverPseudoCheck.isChecked) add("hover")
                    if (focusPseudoCheck.isChecked) add("focus")
                    if (activePseudoCheck.isChecked) add("active")
                }
                controller.launchAsync {
                    controller.forcePseudoStates(nid, forced)
                }
            }
        }
        hoverPseudoCheck.onCheckedChanged = pseudoChanged
        focusPseudoCheck.onCheckedChanged = pseudoChanged
        activePseudoCheck.onCheckedChanged = pseudoChanged
    }

    fun render() {
        controller.withUiRenderLock {
            val root = controller.domRoot
            if (root != null) {
                domTreeView.setRootNodes(listOf(buildTreeNode(root)))
            } else {
                domTreeView.setRootNodes(emptyList())
            }
            domTreeView.selectedNodeId = controller.selectedNodeId.takeIf { it > 0 }?.toString()

            val inlineText = controller.inlineStyleRule?.cssText.orEmpty()
            if (inlineStyleField.value != inlineText) {
                inlineStyleField.value = inlineText
            }

            val bm = controller.boxModel
            boxModelSummary.text =
                "Box: ${bm.width}x${bm.height} | Content ${bm.contentWidth.toInt()}x${bm.contentHeight.toInt()} | " +
                    "Pad ${bm.paddingTop.toInt()}/${bm.paddingRight.toInt()}/${bm.paddingBottom.toInt()}/${bm.paddingLeft.toInt()} | " +
                    "Margin ${bm.marginTop.toInt()}/${bm.marginRight.toInt()}/${bm.marginBottom.toInt()}/${bm.marginLeft.toInt()}"

            matchedRulesContainer.clearChildren()
            for (rule in controller.matchedStyleRules) {
                matchedRulesContainer.addChild(
                    Text(text = "${rule.selectorText} { ${rule.cssText} }")
                )
            }

            val computedRows = controller.computedStyles.entries.take(80).mapIndexed { idx, (k, v) ->
                TableRow(id = "cs-$idx", cells = listOf(TableCell(k), TableCell(v)))
            }
            computedStylesTable.setRows(computedRows)
        }
    }

    private fun buildTreeNode(snap: DevToolsDomNodeSnapshot): TreeNode<DevToolsDomNodeSnapshot> {
        val children = snap.children.map { buildTreeNode(it) }.toMutableList()
        return TreeNode(
            id = snap.nodeId.toString(),
            label = snap.displayLabel(),
            data = snap,
            isExpanded = true,
            children = children
        )
    }
}
