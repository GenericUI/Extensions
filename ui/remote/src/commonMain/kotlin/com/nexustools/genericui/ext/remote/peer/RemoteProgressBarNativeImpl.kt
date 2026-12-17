package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.feedback.ProgressBarNativeImpl

/**
 * Server-side [ProgressBarNativeImpl].
 */
internal class RemoteProgressBarNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.PROGRESS_BAR,
    componentClassPrefix = "",
    htmlTag = "genericui:progressbar",
    session = session
), ProgressBarNativeImpl<String> {

    private var progressState: Float = 0f
    private var indeterminateState: Boolean = false
    private var busyState: Boolean = false

    override fun setProgress(progress: Float) {
        progressState = progress
        emitProps(RemotePropEntry.ofFloat("progress", progress))
    }

    override fun getProgress(): Float = progressState

    override fun setIndeterminate(indeterminate: Boolean) {
        indeterminateState = indeterminate
        emitProps(RemotePropEntry.ofBoolean("indeterminate", indeterminate))
    }

    override fun isIndeterminate(): Boolean = indeterminateState

    override fun setBusy(busy: Boolean) {
        busyState = busy
        emitProps(RemotePropEntry.ofBoolean("busy", busy))
    }

    override fun isBusy(): Boolean = busyState

    override fun setLabel(label: String?) {
        emitProps(RemotePropEntry.ofString("label", label))
    }
}
