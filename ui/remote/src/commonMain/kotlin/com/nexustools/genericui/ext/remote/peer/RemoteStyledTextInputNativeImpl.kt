package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.form.StyledTextInputNativeImpl
import com.nexustools.genericui.style.css.StyledVisualSpec

/**
 * Server-side [StyledTextInputNativeImpl] forwarding curated [StyledVisualSpec] visual states.
 */
internal class RemoteStyledTextInputNativeImpl(
    componentId: String,
    classPrefix: String,
    multiline: Boolean,
    session: RemoteServerSessionBridge
) : RemoteTextInputNativeImpl(
    componentId = componentId,
    classPrefix = classPrefix,
    multiline = multiline,
    session = session,
    kind = RemoteComponentKind.STYLED_TEXT_INPUT
), StyledTextInputNativeImpl<String> {

    private val visualState = RemoteInteractiveVisualsState { base, hover, focus, active, disabled ->
        syncVisualStates(base, hover, focus, active, disabled)
    }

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
