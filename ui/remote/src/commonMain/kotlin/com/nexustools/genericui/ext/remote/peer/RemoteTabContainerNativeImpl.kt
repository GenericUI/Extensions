package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.component.tabs.TabBarStyle
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationKind
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationMessage
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl

/**
 * Server-side [TabContainerNativeImpl].
 */
internal class RemoteTabContainerNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.TAB_CONTAINER,
    componentClassPrefix = "",
    htmlTag = "genericui:tabcontainer",
    session = session
), TabContainerNativeImpl<String> {

    override val supportsNativeFadeTransition: Boolean = true
    private var selectedIndexState: Int = 0
    private var onTabSelectedListener: ((Int) -> Unit)? = null
    private var onTabCloseRequestedListener: ((Int) -> Boolean)? = null

    override fun addTabNative(tabImpl: TabNativeImpl<*>, contentImpl: NativeImpl<*>, index: Int) {
        session.send(
            RemoteTreeMutationMessage(
                mutationKind = RemoteTreeMutationKind.ADD_TAB,
                parentId = componentId,
                childId = resolveRemoteId(contentImpl),
                index = index,
                extraId = resolveRemoteId(tabImpl)
            )
        )
    }

    override fun addTabNative(title: String, contentImpl: NativeImpl<*>, index: Int) {
        session.send(
            RemoteTreeMutationMessage(
                mutationKind = RemoteTreeMutationKind.ADD_TAB,
                parentId = componentId,
                childId = resolveRemoteId(contentImpl),
                index = index,
                extraId = title
            )
        )
    }

    override fun removeTabNative(index: Int) {
        session.send(
            RemoteTreeMutationMessage(
                mutationKind = RemoteTreeMutationKind.REMOVE_TAB,
                parentId = componentId,
                index = index
            )
        )
    }

    override fun setTabTitleNative(index: Int, title: String) {
        emitProps(
            RemotePropEntry.ofInt("renameTabIndex", index),
            RemotePropEntry.ofString("renameTabTitle", title)
        )
    }

    override fun setTabPositionNative(position: TabPosition) {
        emitProps(RemotePropEntry.ofString("tabPosition", position.name))
    }

    override fun setTabBarStyleNative(style: TabBarStyle) {
        emitProps(RemotePropEntry.ofString("tabBarStyle", style.name))
    }

    override fun setFullWidthTabsNative(fullWidth: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("fullWidthTabs", fullWidth))
    }

    override fun setSelectedTabIndex(index: Int, fadeTransition: Boolean) {
        selectedIndexState = index
        emitProps(
            RemotePropEntry.ofInt("selectedTabIndex", index),
            RemotePropEntry.ofBoolean("fadeTransition", fadeTransition)
        )
    }

    override fun getSelectedTabIndex(): Int = selectedIndexState

    override fun setOnTabSelected(listener: ((Int) -> Unit)?) {
        onTabSelectedListener = listener
    }

    override fun setOnTabCloseRequested(listener: ((Int) -> Boolean)?) {
        onTabCloseRequestedListener = listener
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        when (event.eventKind) {
            RemoteEventKind.TAB_SELECTED -> {
                selectedIndexState = event.intValue
                onTabSelectedListener?.invoke(event.intValue)
            }
            RemoteEventKind.TAB_CLOSE_REQUESTED -> {
                onTabCloseRequestedListener?.invoke(event.intValue)
            }
            else -> super.handleSpecificEvent(event)
        }
    }
}
