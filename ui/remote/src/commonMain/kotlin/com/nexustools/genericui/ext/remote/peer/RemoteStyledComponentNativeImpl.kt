package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.style.css.StyledVisualSpec

/**
 * Server-side [StyledComponentNativeImpl] forwarding interactive pseudo-state visual specs.
 */
internal class RemoteStyledComponentNativeImpl(
    componentId: String,
    classPrefix: String,
    htmlTag: String,
    session: RemoteServerSessionBridge
) : RemoteComponentPeer(
    componentId = componentId,
    kind = RemoteComponentKind.STYLED_COMPONENT,
    componentClassPrefix = classPrefix,
    htmlTag = htmlTag,
    session = session
), StyledComponentNativeImpl<String> {

    override fun setStyledVisuals(visuals: StyledVisualSpec) = visualState.updateBase(visuals)
    override fun getStyledVisuals(): StyledVisualSpec = visualState.baseVisuals
    override fun setHoverVisuals(visuals: StyledVisualSpec?) = visualState.updateHover(visuals)
    override fun getHoverVisuals(): StyledVisualSpec? = visualState.hoverVisuals
    override fun setFocusVisuals(visuals: StyledVisualSpec?) = visualState.updateFocus(visuals)
    override fun getFocusVisuals(): StyledVisualSpec? = visualState.focusVisuals
    override fun setActiveVisuals(visuals: StyledVisualSpec?) = visualState.updateActive(visuals)
    override fun getActiveVisuals(): StyledVisualSpec? = visualState.activeVisuals
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) = visualState.updateDisabled(visuals)
    override fun getDisabledVisuals(): StyledVisualSpec? = visualState.disabledVisuals
}
