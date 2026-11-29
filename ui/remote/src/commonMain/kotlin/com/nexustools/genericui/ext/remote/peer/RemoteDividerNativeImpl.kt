package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.layout.DividerNativeImpl

/**
 * Server-side [DividerNativeImpl].
 */
class RemoteDividerNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.DIVIDER,
    componentClassPrefix = "hr",
    htmlTag = "hr",
    session = session
), DividerNativeImpl<String>
