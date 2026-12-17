package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.component.tabs.TabIconPlacement
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationKind
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationMessage
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl

/**
 * Server-side [TabNativeImpl].
 */
internal class RemoteTabNativeImpl(
    componentId: String,
    closable: Boolean,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.TAB,
    componentClassPrefix = "",
    htmlTag = "genericui:tab",
    session = session,
    initialProps = listOf(RemotePropEntry.ofBoolean("closable", closable))
), TabNativeImpl<String> {

    private var onCloseClickedListener: (() -> Unit)? = null
    private var onTitleEditedListener: ((String) -> Unit)? = null

    override fun setTabIdNative(id: String) {
        emitProps(RemotePropEntry.ofString("tabId", id))
    }

    override fun setTitleNative(title: String) {
        emitProps(RemotePropEntry.ofString("title", title))
    }

    override fun setIconNative(icon: String?) {
        emitProps(RemotePropEntry.ofString("icon", icon))
    }

    override fun setIconSizePxNative(sizePx: Int) {
        emitProps(RemotePropEntry.ofInt("iconSizePx", sizePx))
    }

    override fun setIconPlacementNative(placement: TabIconPlacement) {
        emitProps(RemotePropEntry.ofString("iconPlacement", placement.name))
    }

    override fun setTintImageToThemeNative(tintToTheme: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("tintToTheme", tintToTheme))
    }

    override fun setTooltipNative(tooltip: String?) {
        emitProps(RemotePropEntry.ofString("tooltip", tooltip))
    }

    override fun setClosableNative(closable: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("closable", closable))
    }

    override fun setDirtyNative(dirty: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("dirty", dirty))
    }

    override fun setPinnedNative(pinned: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("pinned", pinned))
    }

    override fun setEditableNative(editable: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("editable", editable))
    }

    override fun setBadgeNative(badgeText: String?, variantCss: String?) {
        emitProps(
            RemotePropEntry.ofString("badgeText", badgeText),
            RemotePropEntry.ofString("badgeVariantCss", variantCss)
        )
    }

    override fun setSelectedNative(selected: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("selected", selected))
    }

    override fun setCustomHeaderComponentNative(customImpl: NativeImpl<*>?) {
        val customId = customImpl?.let { resolveRemoteId(it) }
        session.send(
            RemoteTreeMutationMessage(
                mutationKind = RemoteTreeMutationKind.SET_CUSTOM_TAB_HEADER,
                parentId = componentId,
                childId = customId
            )
        )
    }

    override fun setOnCloseClicked(listener: (() -> Unit)?) {
        onCloseClickedListener = listener
    }

    override fun setOnTitleEdited(listener: ((String) -> Unit)?) {
        onTitleEditedListener = listener
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        when (event.eventKind) {
            RemoteEventKind.TAB_CLOSE_CLICKED -> onCloseClickedListener?.invoke()
            RemoteEventKind.TAB_TITLE_EDITED -> event.stringValue?.let { onTitleEditedListener?.invoke(it) }
            else -> super.handleSpecificEvent(event)
        }
    }
}
