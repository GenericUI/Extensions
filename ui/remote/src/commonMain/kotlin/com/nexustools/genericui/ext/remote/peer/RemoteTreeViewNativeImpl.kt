package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.component.lazy.TreeNode
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.lazy.TreeViewNativeImpl

/**
 * Server-side [TreeViewNativeImpl].
 */
internal class RemoteTreeViewNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.TREE_VIEW,
    componentClassPrefix = "",
    htmlTag = "genericui:treeview",
    session = session
), TreeViewNativeImpl<String> {

    private var rootsState: List<TreeNode<*>> = emptyList()
    private val nodesById = linkedMapOf<String, TreeNode<*>>()
    private var onNodeSelectedListener: ((TreeNode<*>) -> Unit)? = null
    private var onNodeDoubleClickedListener: ((TreeNode<*>) -> Unit)? = null
    private var onNodeContextMenuListener: ((TreeNode<*>, Float, Float) -> Unit)? = null
    private var onViewportScrollChangedListener: ((Float, Float) -> Unit)? = null

    private fun flattenTree(
        nodes: List<TreeNode<*>>,
        parentId: String,
        out: MutableList<Triple<String, String, String?>>
    ) {
        for (node in nodes) {
            nodesById[node.id] = node
            val meta = "$parentId|${if (node.isExpanded) "1" else "0"}|${node.iconSvgOrPath ?: ""}"
            out.add(Triple(node.id, node.label, meta))
            if (node.children.isNotEmpty()) {
                flattenTree(node.children, node.id, out)
            }
        }
    }

    override fun setRootNodes(roots: List<TreeNode<*>>) {
        rootsState = roots.toList()
        nodesById.clear()
        val encoded = mutableListOf<Triple<String, String, String?>>()
        flattenTree(rootsState, "", encoded)
        emitProps(RemotePropEntry.ofStringTriples("treeNodes", encoded))
    }

    override fun setSelectedNodeId(nodeId: String?) {
        emitProps(RemotePropEntry.ofString("selectedNodeId", nodeId))
    }

    override fun setOnNodeSelected(listener: ((TreeNode<*>) -> Unit)?) {
        onNodeSelectedListener = listener
    }

    override fun setOnNodeDoubleClicked(listener: ((TreeNode<*>) -> Unit)?) {
        onNodeDoubleClickedListener = listener
    }

    override fun setOnNodeContextMenu(listener: ((TreeNode<*>, Float, Float) -> Unit)?) {
        onNodeContextMenuListener = listener
    }

    override fun setEstimatedRowHeight(rowHeightPx: Float, overscanRows: Int) {
        emitProps(
            RemotePropEntry.ofFloat("estimatedRowHeightPx", rowHeightPx),
            RemotePropEntry.ofInt("overscanRows", overscanRows)
        )
    }

    override fun setOnViewportScrollChanged(listener: ((scrollOffsetPx: Float, viewportHeightPx: Float) -> Unit)?) {
        onViewportScrollChangedListener = listener
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        when (event.eventKind) {
            RemoteEventKind.TREE_NODE_SELECTED -> {
                event.stringValue?.let { nodesById[it] }?.let { onNodeSelectedListener?.invoke(it) }
            }
            RemoteEventKind.TREE_NODE_DOUBLE_CLICKED -> {
                event.stringValue?.let { nodesById[it] }?.let { onNodeDoubleClickedListener?.invoke(it) }
            }
            RemoteEventKind.CONTEXT_MENU -> {
                val node = event.stringValue?.let { nodesById[it] }
                if (node != null) {
                    onNodeContextMenuListener?.invoke(node, event.x, event.y)
                } else {
                    super.handleSpecificEvent(event)
                }
            }
            RemoteEventKind.SCROLL -> {
                onViewportScrollChangedListener?.invoke(event.y, event.height.toFloat().coerceAtLeast(1f))
            }
            else -> super.handleSpecificEvent(event)
        }
    }
}
