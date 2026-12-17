package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.enums.dialog.DialogPresentationStyle
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.dialog.DialogWindowNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl

/**
 * Server-side [DialogWindowNativeImpl].
 */
internal class RemoteDialogWindowNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.DIALOG_WINDOW,
    componentClassPrefix = "",
    htmlTag = "genericui:dialog",
    session = session
), DialogWindowNativeImpl<String> {

    private var titleState: String = ""
    private var presentationStyleState: DialogPresentationStyle = DialogPresentationStyle.MODAL_CENTERED
    private var onDialogClosedListener: (() -> Unit)? = null

    override fun setTitle(title: String) {
        titleState = title
        emitProps(RemotePropEntry.ofString("title", title))
    }

    override fun getTitle(): String = titleState

    override fun setPresentationStyle(style: DialogPresentationStyle) {
        presentationStyleState = style
        emitProps(RemotePropEntry.ofString("presentationStyle", style.name))
    }

    override fun getPresentationStyle(): DialogPresentationStyle = presentationStyleState

    override fun setModal(modal: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("modal", modal))
    }

    override fun setFullscreen(fullscreen: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("fullscreen", fullscreen))
    }

    override fun setClosable(closable: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("closable", closable))
    }

    override fun setDismissOnBackdropClick(dismissOnBackdropClick: Boolean) {
        emitProps(RemotePropEntry.ofBoolean("dismissOnBackdropClick", dismissOnBackdropClick))
    }

    override fun setBounds(x: Int, y: Int, width: Int, height: Int) {
        emitProps(
            RemotePropEntry.ofInt("x", x),
            RemotePropEntry.ofInt("y", y),
            RemotePropEntry.ofInt("width", width),
            RemotePropEntry.ofInt("height", height)
        )
    }

    override fun showDialog(ownerWindow: WindowNativeImpl<*>?) {
        val ownerId = ownerWindow?.let { resolveRemoteId(it) }
        emitProps(
            RemotePropEntry.ofString("ownerWindowId", ownerId),
            RemotePropEntry.ofBoolean("dialogOpen", true)
        )
    }

    override fun closeDialog() {
        emitProps(RemotePropEntry.ofBoolean("dialogOpen", false))
    }

    override fun setOnDialogClosed(listener: (() -> Unit)?) {
        onDialogClosedListener = listener
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        if (event.eventKind == RemoteEventKind.DIALOG_CLOSED) {
            onDialogClosedListener?.invoke()
        } else {
            super.handleSpecificEvent(event)
        }
    }
}
