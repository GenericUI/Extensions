package com.nexustools.genericui.ext.alien.impl

import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.style.css.StyledVisualSpec

/**
 * Shared helper synchronizing [StyledVisualSpec] base and interactive (`:hover`, `:focus`,
 * `:active`, `:disabled`) overrides onto an [AlienWidgetNode].
 */
internal object AlienStyledVisualSyncUtil {

    fun resolveInteractiveVisuals(
        node: AlienWidgetNode,
        baseVisuals: StyledVisualSpec,
        hoverVisuals: StyledVisualSpec?,
        focusVisuals: StyledVisualSpec?,
        activeVisuals: StyledVisualSpec?,
        disabledVisuals: StyledVisualSpec?,
        isEnabled: Boolean,
        isHovered: Boolean,
        isFocused: Boolean,
        isActivePressed: Boolean
    ): StyledVisualSpec {
        val computed = node.computedStyle
        val computedBase = StyledVisualSpec.fromComponentAndComputed(node.inlineComponentStyle, computed)
        var effective = computedBase.mergeWith(baseVisuals)

        if (!isEnabled) {
            val computedDisabled = computed?.disabledStyle?.let { StyledVisualSpec.fromComputedStyle(it) }
            return effective.mergeWith(computedDisabled).mergeWith(disabledVisuals)
        }
        if (isHovered) {
            val computedHover = computed?.hoverStyle?.let { StyledVisualSpec.fromComputedStyle(it) }
            effective = effective.mergeWith(computedHover).mergeWith(hoverVisuals)
        }
        if (isFocused) {
            val computedFocus = computed?.focusStyle?.let { StyledVisualSpec.fromComputedStyle(it) }
            effective = effective.mergeWith(computedFocus).mergeWith(focusVisuals)
        }
        if (isActivePressed) {
            val computedActive = computed?.activeStyle?.let { StyledVisualSpec.fromComputedStyle(it) }
            effective = effective.mergeWith(computedActive).mergeWith(activeVisuals)
        }
        return effective
    }

    fun applyVisualsToNode(node: AlienWidgetNode, effective: StyledVisualSpec) {
        node.styledVisualOverride = effective
        node.backgroundGradient = effective.backgroundGradient
        effective.opacity?.let { node.opacity = it.coerceIn(0f, 1f) }
        effective.padding?.let { node.padding = it }
        node.markLayoutDirty()
        node.invalidateBounds()
    }
}

internal class AlienInteractiveVisualsState(
    private val impl: AlienImpl
) {
    var baseVisuals: StyledVisualSpec = StyledVisualSpec()
    var hoverVisuals: StyledVisualSpec? = null
    var focusVisuals: StyledVisualSpec? = null
    var activeVisuals: StyledVisualSpec? = null
    var disabledVisuals: StyledVisualSpec? = null

    fun sync() {
        AlienStyledVisualSyncUtil.applyVisualsToNode(impl.node, resolve())
    }

    fun updateBase(visuals: StyledVisualSpec) {
        baseVisuals = visuals
        sync()
    }

    fun updateHover(visuals: StyledVisualSpec?) {
        hoverVisuals = visuals
        sync()
    }

    fun updateFocus(visuals: StyledVisualSpec?) {
        focusVisuals = visuals
        sync()
    }

    fun updateActive(visuals: StyledVisualSpec?) {
        activeVisuals = visuals
        sync()
    }

    fun updateDisabled(visuals: StyledVisualSpec?) {
        disabledVisuals = visuals
        sync()
    }

    fun resolve(): StyledVisualSpec =
        AlienStyledVisualSyncUtil.resolveInteractiveVisuals(
            node = impl.node,
            baseVisuals = baseVisuals,
            hoverVisuals = hoverVisuals,
            focusVisuals = focusVisuals,
            activeVisuals = activeVisuals,
            disabledVisuals = disabledVisuals,
            isEnabled = impl.isEnabled(),
            isHovered = impl.isHoveredState(),
            isFocused = impl.isFocusedState(),
            isActivePressed = impl.isActivePressedState()
        )
}
