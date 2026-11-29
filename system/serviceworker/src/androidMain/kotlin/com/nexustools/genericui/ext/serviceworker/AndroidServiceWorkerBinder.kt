package com.nexustools.genericui.ext.serviceworker

import com.nexustools.knode.ipc.AndroidServiceIpcBinder
import com.nexustools.knode.ipc.IpcConfig
import com.nexustools.knode.ipc.IpcPacket

/**
 * Android Binder linking UI Activities/clients to the [AndroidServiceWorkerController] service host
 * on top of KNode's [AndroidServiceIpcBinder] BinaryJson chunked Binder transport.
 */
class AndroidServiceWorkerBinder internal constructor(
    internal val controller: AndroidServiceWorkerController,
    config: IpcConfig = IpcConfig(),
    onPacketReceived: ((IpcPacket) -> IpcPacket?)? = null
) : AndroidServiceIpcBinder(
    config = config,
    onPacketReceived = onPacketReceived
)
