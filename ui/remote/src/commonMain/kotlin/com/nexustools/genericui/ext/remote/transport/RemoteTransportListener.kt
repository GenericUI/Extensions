package com.nexustools.genericui.ext.remote.transport

import com.nexustools.knode.io.KNodeDisposable

/**
 * Listening server transport accepting incoming [RemoteTransportConnection]s.
 */
interface RemoteTransportListener : KNodeDisposable {
    val isListening: Boolean
    val boundPort: Int
    val boundAddress: String

    fun onConnection(listener: (RemoteTransportConnection) -> Unit): KNodeDisposable
    fun onError(listener: (Throwable) -> Unit): KNodeDisposable
    fun close()

    override fun dispose() {
        close()
    }
}
