package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.component.dock.DockHeaderAction
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.dock.DockPanelNativeImpl
import com.nexustools.genericui.window.TitleBar

/**
 * Server-side [DockPanelNativeImpl].
 */
internal class RemoteDockPanelNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.DOCK_PANEL,
    componentClassPrefix = "",
    htmlTag = "genericui:dockpanel",
    session = session
), DockPanelNativeImpl<String> {

    private var titleState: String = ""
    private var collapsedState: Boolean = false
    private var floatingState: Boolean = false
    private var headerActionsState: List<DockHeaderAction> = emptyList()
    private var titleBarInstructionsState: TitleBar? = null
    private var onCollapsedChangedListener: ((Boolean) -> Unit)? = null

    override fun setTitle(title: String) {
        titleState = title
        emitProps(RemotePropEntry.ofString("title", title))
    }

    override fun getTitle(): String = titleState

    override fun setIcon(icon: String?) {
        emitProps(RemotePropEntry.ofString("icon", icon))
    }

    override fun setCollapsed(collapsed: Boolean) {
        collapsedState = collapsed
        emitProps(RemotePropEntry.ofBoolean("collapsed", collapsed))
    }

    override fun isCollapsed(): Boolean = collapsedState

    override fun setOnCollapsedChanged(listener: ((Boolean) -> Unit)?) {
        onCollapsedChangedListener = listener
    }

    override fun setFloating(floating: Boolean) {
        floatingState = floating
        emitProps(RemotePropEntry.ofBoolean("floating", floating))
    }

    override fun isFloating(): Boolean = floatingState

    override fun setHeaderActions(actions: List<DockHeaderAction>) {
        headerActionsState = actions.toList()
        emitProps(
            RemotePropEntry.ofStringTriples(
                "headerActions",
                actions.map { Triple(it.id, it.label, it.iconSvgOrPath) }
            )
        )
    }

    override fun getHeaderActions(): List<DockHeaderAction> = headerActionsState

    override fun applyTitleBarInstructions(titleBar: TitleBar?) {
        titleBarInstructionsState = titleBar
        emitProps(
            RemotePropEntry.ofString("panelTitleBarTitle", titleBar?.let { titleState })
        )
    }

    override fun getTitleBarInstructions(): TitleBar? = titleBarInstructionsState

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        when (event.eventKind) {
            RemoteEventKind.PANEL_COLLAPSED_CHANGED -> {
                collapsedState = event.boolValue
                onCollapsedChangedListener?.invoke(event.boolValue)
            }
            RemoteEventKind.CLICK -> {
                val actionId = event.stringValue
                if (actionId != null) {
                    headerActionsState.firstOrNull { it.id == actionId }?.onClick?.invoke()
                } else {
                    super.handleSpecificEvent(event)
                }
            }
            else -> super.handleSpecificEvent(event)
        }
    }
}
