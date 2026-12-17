package com.nexustools.genericui.ext.alien.impl

import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.style.css.StyledVisualSpec

/**
 * Self-rendered [StyledComponentNativeImpl] implementation (`AlienStyledComponentImpl`) in
 * `:extensions:alien`, supporting full [StyledVisualSpec] properties and interactive `:hover`,
 * `:focus`, `:active`, and `:disabled` visual state overrides.
 */
internal class AlienStyledComponentImpl(
    componentClassPrefix: String = "styled-component",
    tagName: String = "genericui:styled-component",
    session: AlienRenderSession? = null
) : AlienImpl(
    componentClassPrefix = componentClassPrefix,
    tagName = tagName,
    session = session
), StyledComponentNativeImpl<Any?> {

    private val visualState = AlienInteractiveVisualsState(this)

    override fun setStyledVisuals(visuals: StyledVisualSpec) = visualState.updateBase(visuals)

    override fun getStyledVisuals(): StyledVisualSpec =
        StyledVisualSpec.fromComponentAndComputed(node.inlineComponentStyle, node.computedStyle)
            .mergeWith(visualState.baseVisuals)

    override fun setHoverVisuals(visuals: StyledVisualSpec?) = visualState.updateHover(visuals)
    override fun getHoverVisuals(): StyledVisualSpec? = visualState.hoverVisuals
    override fun setFocusVisuals(visuals: StyledVisualSpec?) = visualState.updateFocus(visuals)
    override fun getFocusVisuals(): StyledVisualSpec? = visualState.focusVisuals
    override fun setActiveVisuals(visuals: StyledVisualSpec?) = visualState.updateActive(visuals)
    override fun getActiveVisuals(): StyledVisualSpec? = visualState.activeVisuals
    override fun setDisabledVisuals(visuals: StyledVisualSpec?) = visualState.updateDisabled(visuals)
    override fun getDisabledVisuals(): StyledVisualSpec? = visualState.disabledVisuals

    override fun setHoveredState(hovered: Boolean) {
        super<AlienImpl>.setHoveredState(hovered)
        visualState.sync()
    }

    override fun setFocusedState(focused: Boolean) {
        super<AlienImpl>.setFocusedState(focused)
        visualState.sync()
    }

    override fun setActivePressedState(active: Boolean) {
        super<AlienImpl>.setActivePressedState(active)
        visualState.sync()
    }

    override fun setEnabled(enabled: Boolean) {
        super<AlienImpl>.setEnabled(enabled)
        visualState.sync()
    }

    override fun resolveCurrentVisuals(): StyledVisualSpec = visualState.resolve()
}
