package com.nexustools.genericui.ext.remote.transport

import com.nexustools.genericui.ext.remote.protocol.RemoteProtocolFrame
import com.nexustools.knode.io.KNodeDisposable

/**
 * Full-duplex framed binary connection between a remote UI server and client.
 */
interface RemoteTransportConnection : KNodeDisposable {
    val transportDescription: String
    val isOpen: Boolean

    fun sendFrame(frame: RemoteProtocolFrame)
    fun onFrame(listener: (RemoteProtocolFrame) -> Unit): KNodeDisposable
    fun onClose(listener: () -> Unit): KNodeDisposable
    fun onError(listener: (Throwable) -> Unit): KNodeDisposable
    fun close()

    override fun dispose() {
        close()
    }
}
