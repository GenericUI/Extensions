package com.nexustools.genericui.ext.alien.impl

import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.nativeimpl.action.StyledButtonNativeImpl
import com.nexustools.genericui.style.css.StyledVisualSpec

/**
 * Self-rendered [StyledButtonNativeImpl] implementation (`StyledButtonAlienImpl`) in `:extensions:alien`.
 */
internal class StyledButtonAlienImpl(
    componentClassPrefix: String = "styled-btn",
    session: AlienRenderSession? = null
) : ButtonAlienImpl(
    componentClassPrefix = componentClassPrefix,
    session = session
), StyledButtonNativeImpl<Any?> {

    private val visualState = AlienInteractiveVisualsState(this)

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

    override fun setHoveredState(hovered: Boolean) {
        super<ButtonAlienImpl>.setHoveredState(hovered)
        visualState.sync()
    }

    override fun setFocusedState(focused: Boolean) {
        super<ButtonAlienImpl>.setFocusedState(focused)
        visualState.sync()
    }

    override fun setActivePressedState(active: Boolean) {
        super<ButtonAlienImpl>.setActivePressedState(active)
        visualState.sync()
    }

    override fun setEnabled(enabled: Boolean) {
        super<ButtonAlienImpl>.setEnabled(enabled)
        visualState.sync()
    }

    override fun resolveCurrentVisuals(): StyledVisualSpec = visualState.resolve()
}
