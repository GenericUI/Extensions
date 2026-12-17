package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge

/**
 * Server-side [com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl] proxied to a real GenericUI container on the remote client.
 */
internal open class RemoteContainerNativeImpl(
    componentId: String,
    classPrefix: String,
    htmlTag: String,
    session: RemoteServerSessionBridge,
    kind: RemoteComponentKind = RemoteComponentKind.CONTAINER
) : RemoteComponentPeer(
    componentId = componentId,
    kind = kind,
    componentClassPrefix = classPrefix,
    htmlTag = htmlTag,
    session = session
)
