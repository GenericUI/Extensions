package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.style.css.StyledVisualSpec

/**
 * Server-side [StyledComponentNativeImpl] forwarding interactive pseudo-state visual specs.
 */
class RemoteStyledComponentNativeImpl(
    componentId: String,
    classPrefix: String,
    htmlTag: String,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.STYLED_COMPONENT,
    componentClassPrefix = classPrefix,
    htmlTag = htmlTag,
    session = session
), StyledComponentNativeImpl<String> {

    private var baseVisuals: StyledVisualSpec = StyledVisualSpec()
    private var hoverVisuals: StyledVisualSpec? = null
    private var focusVisuals: StyledVisualSpec? = null
    private var activeVisuals: StyledVisualSpec? = null
    private var disabledVisuals: StyledVisualSpec? = null

    private fun pushVisuals() {
        syncVisualStates(baseVisuals, hoverVisuals, focusVisuals, activeVisuals, disabledVisuals)
    }

    override fun setStyledVisuals(visuals: StyledVisualSpec) {
        baseVisuals = visuals
        pushVisuals()
    }

    override fun getStyledVisuals(): StyledVisualSpec = baseVisuals

    override fun setHoverVisuals(visuals: StyledVisualSpec?) {
        hoverVisuals = visuals
        pushVisuals()
    }

    override fun getHoverVisuals(): StyledVisualSpec? = hoverVisuals

    override fun setFocusVisuals(visuals: StyledVisualSpec?) {
        focusVisuals = visuals
        pushVisuals()
    }

    override fun getFocusVisuals(): StyledVisualSpec? = focusVisuals

    override fun setActiveVisuals(visuals: StyledVisualSpec?) {
        activeVisuals = visuals
        pushVisuals()
    }

    override fun getActiveVisuals(): StyledVisualSpec? = activeVisuals

    override fun setDisabledVisuals(visuals: StyledVisualSpec?) {
        disabledVisuals = visuals
        pushVisuals()
    }

    override fun getDisabledVisuals(): StyledVisualSpec? = disabledVisuals
}
