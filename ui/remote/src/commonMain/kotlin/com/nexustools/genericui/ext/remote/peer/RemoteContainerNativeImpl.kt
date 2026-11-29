package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl

/**
 * Server-side [ContainerNativeImpl] proxied to a real GenericUI container on the remote client.
 */
open class RemoteContainerNativeImpl(
    componentId: String,
    classPrefix: String,
    htmlTag: String,
    session: RemoteServerSessionBridge,
    kind: RemoteComponentKind = RemoteComponentKind.CONTAINER
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = kind,
    componentClassPrefix = classPrefix,
    htmlTag = htmlTag,
    session = session
), ContainerNativeImpl<String>
