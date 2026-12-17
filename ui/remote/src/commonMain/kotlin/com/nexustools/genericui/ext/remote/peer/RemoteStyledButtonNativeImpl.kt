package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.action.StyledButtonNativeImpl
import com.nexustools.genericui.style.css.StyledVisualSpec

/**
 * Server-side [StyledButtonNativeImpl] syncing interactive visual states and button label.
 */
internal class RemoteStyledButtonNativeImpl(
    componentId: String,
    classPrefix: String,
    session: RemoteServerSessionBridge
) : RemoteComponentPeer(
    componentId = componentId,
    kind = RemoteComponentKind.STYLED_BUTTON,
    componentClassPrefix = classPrefix,
    htmlTag = "button",
    session = session
), StyledButtonNativeImpl<String> {

    override fun setBaseVisuals(visuals: StyledVisualSpec) = visualState.updateBase(visuals)
    override fun getBaseVisuals(): StyledVisualSpec = visualState.baseVisuals
    override fun setHoverVisuals(visuals: StyledVisualSpec?) = visualState.updateHover(visuals)
    override fun getHoverVisuals(): StyledVisualSpec? = visualState.hoverVisuals
    override fun setFocusVisuals(visuals: StyledVisualSpec?) = visualState.updateFocus(visuals)
    override fun getFocusVisuals(): StyledVisualSpec? = visualState.focusVisuals
    override fun setActiveVisuals(visuals: StyledVisualSpec?) = visualState.updateActive(visuals)
    override fun getActiveVisuals(): StyledVisualSpec? = visualState.activeVisuals
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) = visualState.updateDisabled(visuals)
    override fun getDisabledVisuals(): StyledVisualSpec? = visualState.disabledVisuals
}
