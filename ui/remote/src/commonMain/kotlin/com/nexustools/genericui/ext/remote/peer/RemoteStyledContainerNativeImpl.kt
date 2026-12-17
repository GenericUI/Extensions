package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.layout.StyledContainerNativeImpl
import com.nexustools.genericui.style.css.StyledVisualSpec

/**
 * Server-side [StyledContainerNativeImpl] forwarding curated [StyledVisualSpec] visual states.
 */
internal class RemoteStyledContainerNativeImpl(
    componentId: String,
    classPrefix: String,
    htmlTag: String,
    session: RemoteServerSessionBridge
) : RemoteComponentPeer(
    componentId = componentId,
    kind = RemoteComponentKind.STYLED_CONTAINER,
    componentClassPrefix = classPrefix,
    htmlTag = htmlTag,
    session = session
), StyledContainerNativeImpl<String> {

    override fun setStyledVisuals(visuals: StyledVisualSpec) = visualState.updateBase(visuals)

    override fun getStyledVisuals(): StyledVisualSpec = visualState.baseVisuals
}
