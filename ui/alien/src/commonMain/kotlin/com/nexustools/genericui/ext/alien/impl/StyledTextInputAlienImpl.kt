package com.nexustools.genericui.ext.alien.impl

import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.ext.alien.AlienResolvedVisualStyle
import com.nexustools.genericui.nativeimpl.form.StyledTextInputNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.StyledVisualSpec

/**
 * Self-rendered [StyledTextInputNativeImpl] implementation (`StyledTextInputAlienImpl`) in `:extensions:alien`.
 */
internal class StyledTextInputAlienImpl(
    multiline: Boolean = false,
    componentClassPrefix: String = if (multiline) "styled-textarea" else "styled-textfield",
    session: AlienRenderSession? = null
) : TextInputAlienImpl(
    multiline = multiline,
    componentClassPrefix = componentClassPrefix,
    tagName = if (multiline) "textarea" else "input",
    session = session
), StyledTextInputNativeImpl<Any?> {

    private val visualState = AlienInteractiveVisualsState(this)

    override fun resolvePlaceholderColor(style: AlienResolvedVisualStyle): RgbaColor =
        resolveCurrentVisuals().placeholderColor ?: super.resolvePlaceholderColor(style)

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
        super<TextInputAlienImpl>.setHoveredState(hovered)
        visualState.sync()
    }

    override fun setFocusedState(focused: Boolean) {
        super<TextInputAlienImpl>.setFocusedState(focused)
        visualState.sync()
    }

    override fun setActivePressedState(active: Boolean) {
        super<TextInputAlienImpl>.setActivePressedState(active)
        visualState.sync()
    }

    override fun setEnabled(enabled: Boolean) {
        super<TextInputAlienImpl>.setEnabled(enabled)
        visualState.sync()
    }

    override fun resolveCurrentVisuals(): StyledVisualSpec = visualState.resolve()
}
