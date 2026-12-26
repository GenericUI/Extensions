package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.form.styled.StyledTextField
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.ext.remote.protocol.RemoteStylePayload
import com.nexustools.genericui.ext.remote.protocol.RemoteStyledVisualsSnapshot
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdateStyleMessage
import com.nexustools.genericui.nativeimpl.action.StyledButtonNativeImpl
import com.nexustools.genericui.nativeimpl.form.StyledTextInputNativeImpl
import com.nexustools.genericui.nativeimpl.layout.StyledContainerNativeImpl
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssResolveContext
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.threading.GenericUiThreading

/**
 * Bidirectional mapper converting GenericUI style models ([ComputedStyle], [ComponentStyle],
 * [ComponentBootstrap], [StyledVisualSpec]) to/from compact binary [RemoteStylePayload] values.
 */
internal object RemoteStyleMapper {

    private val defaultCtx = CssResolveContext()

    private fun resolvePx(len: CssLength?): Float? =
        if (len == null || len.isPercentage) null else len.resolvePx(defaultCtx)

    private fun resolvePct(len: CssLength?): Float? =
        if (len != null && len.isPercentage) len.value else null

    fun toVisualSnapshot(visuals: StyledVisualSpec?): RemoteStyledVisualsSnapshot? {
        visuals ?: return null
        return RemoteStyledVisualsSnapshot(
            backgroundColorArgb = visuals.backgroundColor?.toArgbInt(),
            textColorArgb = visuals.textColor?.toArgbInt(),
            borderColorArgb = visuals.borderColor?.toArgbInt(),
            borderWidthPx = visuals.borderWidthPx,
            borderStyleName = visuals.borderStyle?.name,
            borderRadiusPx = visuals.borderRadiusPx,
            opacity = visuals.opacity,
            paddingTop = visuals.padding?.top,
            paddingRight = visuals.padding?.right,
            paddingBottom = visuals.padding?.bottom,
            paddingLeft = visuals.padding?.left,
            widthPx = visuals.widthPx,
            heightPx = visuals.heightPx,
            minWidthPx = visuals.minWidthPx,
            minHeightPx = visuals.minHeightPx,
            gapPx = visuals.gapPx,
            boxShadowColorArgb = visuals.boxShadowColor?.toArgbInt(),
            boxShadowBlurPx = visuals.boxShadowBlurPx,
            focusRingColorArgb = visuals.focusRingColor?.toArgbInt(),
            focusRingWidthPx = visuals.focusRingWidthPx,
            backdropBlurPx = visuals.backdropBlurPx,
            placeholderColorArgb = visuals.placeholderColor?.toArgbInt(),
            fontSizePx = visuals.fontSizePx,
            fontFamily = visuals.fontFamily,
            fontWeightNumeric = visuals.fontWeightNumeric
        )
    }

    fun mergeComputed(base: RemoteStylePayload?, style: ComputedStyle): RemoteStylePayload {
        val prev = base ?: RemoteStylePayload()
        return prev.copy(
            widthPx = resolvePx(style.width) ?: prev.widthPx,
            widthPercent = resolvePct(style.width) ?: prev.widthPercent,
            heightPx = resolvePx(style.height) ?: prev.heightPx,
            heightPercent = resolvePct(style.height) ?: prev.heightPercent,
            minWidthPx = resolvePx(style.minWidth) ?: prev.minWidthPx,
            minHeightPx = resolvePx(style.minHeight) ?: prev.minHeightPx,
            maxWidthPx = resolvePx(style.maxWidth) ?: prev.maxWidthPx,
            maxHeightPx = resolvePx(style.maxHeight) ?: prev.maxHeightPx,
            paddingTopPx = resolvePx(style.paddingTop ?: style.padding?.top) ?: prev.paddingTopPx,
            paddingRightPx = resolvePx(style.paddingRight ?: style.padding?.right) ?: prev.paddingRightPx,
            paddingBottomPx = resolvePx(style.paddingBottom ?: style.padding?.bottom) ?: prev.paddingBottomPx,
            paddingLeftPx = resolvePx(style.paddingLeft ?: style.padding?.left) ?: prev.paddingLeftPx,
            marginTopPx = resolvePx(style.marginTop ?: style.margin?.top) ?: prev.marginTopPx,
            marginRightPx = resolvePx(style.marginRight ?: style.margin?.right) ?: prev.marginRightPx,
            marginBottomPx = resolvePx(style.marginBottom ?: style.margin?.bottom) ?: prev.marginBottomPx,
            marginLeftPx = resolvePx(style.marginLeft ?: style.margin?.left) ?: prev.marginLeftPx,
            gapPx = resolvePx(style.gap) ?: prev.gapPx,
            flexGrow = style.flexGrow ?: prev.flexGrow,
            flexShrink = style.flexShrink ?: prev.flexShrink,
            flexDirection = style.flexDirection?.name ?: prev.flexDirection,
            flexWrap = style.flexWrap?.name ?: prev.flexWrap,
            justifyContent = style.justifyContent?.name ?: prev.justifyContent,
            alignItems = style.alignItems?.name ?: prev.alignItems,
            alignSelf = style.alignSelf?.name ?: prev.alignSelf,
            display = style.display?.name ?: prev.display,
            position = style.position?.name ?: prev.position,
            overflowX = (style.overflowX ?: style.overflow)?.name ?: prev.overflowX,
            overflowY = (style.overflowY ?: style.overflow)?.name ?: prev.overflowY,
            opacity = style.opacity,
            zIndex = style.zIndex ?: prev.zIndex,
            backgroundColorArgb = style.backgroundColor?.toArgbInt() ?: prev.backgroundColorArgb,
            textColorArgb = style.textColor?.toArgbInt() ?: prev.textColorArgb,
            borderColorArgb = style.borderColor?.toArgbInt() ?: prev.borderColorArgb,
            borderWidthPx = resolvePx(style.borderTopWidth ?: style.borderWidth?.top) ?: prev.borderWidthPx,
            borderRadiusPx = resolvePx(style.borderRadius?.topLeft) ?: prev.borderRadiusPx,
            fontSizePx = resolvePx(style.fontSize) ?: prev.fontSizePx,
            fontWeightNumeric = style.fontWeightNumeric ?: prev.fontWeightNumeric,
            textAlign = style.textAlign?.name ?: prev.textAlign
        )
    }

    fun mergeComponentStyle(base: RemoteStylePayload?, style: ComponentStyle): RemoteStylePayload {
        val prev = base ?: RemoteStylePayload()
        return prev.copy(
            widthPx = resolvePx(style.width) ?: prev.widthPx,
            widthPercent = resolvePct(style.width) ?: prev.widthPercent,
            heightPx = resolvePx(style.height) ?: prev.heightPx,
            heightPercent = resolvePct(style.height) ?: prev.heightPercent,
            minWidthPx = resolvePx(style.minWidth) ?: prev.minWidthPx,
            minHeightPx = resolvePx(style.minHeight) ?: prev.minHeightPx,
            maxWidthPx = resolvePx(style.maxWidth) ?: prev.maxWidthPx,
            maxHeightPx = resolvePx(style.maxHeight) ?: prev.maxHeightPx,
            paddingTopPx = resolvePx(style.paddingTop ?: style.padding?.top) ?: prev.paddingTopPx,
            paddingRightPx = resolvePx(style.paddingRight ?: style.padding?.right) ?: prev.paddingRightPx,
            paddingBottomPx = resolvePx(style.paddingBottom ?: style.padding?.bottom) ?: prev.paddingBottomPx,
            paddingLeftPx = resolvePx(style.paddingLeft ?: style.padding?.left) ?: prev.paddingLeftPx,
            marginTopPx = resolvePx(style.marginTop ?: style.margin?.top) ?: prev.marginTopPx,
            marginRightPx = resolvePx(style.marginRight ?: style.margin?.right) ?: prev.marginRightPx,
            marginBottomPx = resolvePx(style.marginBottom ?: style.margin?.bottom) ?: prev.marginBottomPx,
            marginLeftPx = resolvePx(style.marginLeft ?: style.margin?.left) ?: prev.marginLeftPx,
            gapPx = resolvePx(style.gap) ?: prev.gapPx,
            flexGrow = style.flexGrow ?: prev.flexGrow,
            flexShrink = style.flexShrink ?: prev.flexShrink,
            flexDirection = style.flexDirection?.name ?: prev.flexDirection,
            flexWrap = style.flexWrap?.name ?: prev.flexWrap,
            justifyContent = style.justifyContent?.name ?: prev.justifyContent,
            alignItems = style.alignItems?.name ?: prev.alignItems,
            alignSelf = style.alignSelf?.name ?: prev.alignSelf,
            display = style.display?.name ?: prev.display,
            position = style.position?.name ?: prev.position,
            overflowX = (style.overflowX ?: style.overflow)?.name ?: prev.overflowX,
            overflowY = (style.overflowY ?: style.overflow)?.name ?: prev.overflowY,
            opacity = style.opacity ?: prev.opacity,
            zIndex = style.zIndex ?: prev.zIndex,
            backgroundColorArgb = style.backgroundColor?.toArgbInt() ?: prev.backgroundColorArgb,
            textColorArgb = style.color?.toArgbInt() ?: prev.textColorArgb,
            borderColorArgb = style.borderColor?.toArgbInt() ?: prev.borderColorArgb,
            borderWidthPx = resolvePx(style.borderTopWidth ?: style.borderWidth?.top) ?: prev.borderWidthPx,
            borderRadiusPx = resolvePx(style.borderRadius?.topLeft) ?: prev.borderRadiusPx,
            fontSizePx = resolvePx(style.fontSize) ?: prev.fontSizePx,
            fontWeightNumeric = style.fontWeightNumeric ?: prev.fontWeightNumeric,
            textAlign = style.textAlign?.name ?: prev.textAlign
        )
    }

    fun mergeBootstrap(base: RemoteStylePayload?, bootstrap: ComponentBootstrap): RemoteStylePayload {
        val prev = base ?: RemoteStylePayload()
        return prev.copy(
            bootstrapType = bootstrap.getType()?.name ?: prev.bootstrapType,
            bootstrapSize = bootstrap.getSize()?.name ?: prev.bootstrapSize,
            bootstrapOutline = bootstrap.isOutline(),
            bootstrapDisplay = bootstrap.getDisplay()?.name ?: prev.bootstrapDisplay,
            bootstrapGap = bootstrap.getGap()?.name ?: prev.bootstrapGap,
            bootstrapPadding = bootstrap.getPadding()?.name ?: prev.bootstrapPadding,
            bootstrapMargin = bootstrap.getMargin()?.name ?: prev.bootstrapMargin,
            bootstrapTextAlignment = bootstrap.getTextAlignment()?.name ?: prev.bootstrapTextAlignment
        )
    }

    private fun argbToRgba(argb: Int): RgbaColor = RgbaColor(
        r = (argb ushr 16) and 0xFF,
        g = (argb ushr 8) and 0xFF,
        b = argb and 0xFF,
        a = (argb ushr 24) and 0xFF
    )

    fun applyStyleMessage(target: AbstractComponent, msg: RemoteUpdateStyleMessage) {
        if (msg.customClasses.isNotEmpty() || target.getClass().isNotEmpty()) {
            target.setClass(msg.customClasses)
        }
        target.isVisible = msg.visible
        target.isEnabled = msg.enabled
        target.tooltipText = msg.tooltipText
        if (msg.attributes.isNotEmpty()) {
            GenericUiThreading.runOnUi {
                for ((k, v) in msg.attributes) {
                    target.nativeImpl?.setAttribute(k, v)
                }
            }
        }
        val payload = msg.stylePayload ?: return
        val bs = target.bootstrap
        payload.bootstrapType?.let { name -> BootstrapType.entries.firstOrNull { it.name == name }?.let { bs.setType(it) } }
        payload.bootstrapSize?.let { name -> BootstrapSize.entries.firstOrNull { it.name == name }?.let { bs.setSize(it) } }
        payload.bootstrapOutline?.let { bs.setOutline(it) }
        payload.bootstrapDisplay?.let { name -> DisplayMode.entries.firstOrNull { it.name == name }?.let { bs.setDisplay(it) } }
        payload.bootstrapGap?.let { name -> SpacingScale.entries.firstOrNull { it.name == name }?.let { bs.setGap(it) } }
        payload.bootstrapPadding?.let { name -> SpacingScale.entries.firstOrNull { it.name == name }?.let { bs.setPadding(it) } }
        payload.bootstrapMargin?.let { name -> SpacingScale.entries.firstOrNull { it.name == name }?.let { bs.setMargin(it) } }
        payload.bootstrapTextAlignment?.let { name -> TextAlignment.entries.firstOrNull { it.name == name }?.let { bs.setTextAlignment(it) } }

        val st = target.style
        payload.widthPx?.let { st.width = CssLength(it, CssUnit.PX) }
        payload.widthPercent?.let { st.width = CssLength(it, CssUnit.PERCENT) }
        payload.heightPx?.let { st.height = CssLength(it, CssUnit.PX) }
        payload.heightPercent?.let { st.height = CssLength(it, CssUnit.PERCENT) }
        payload.minWidthPx?.let { st.minWidth = CssLength(it, CssUnit.PX) }
        payload.minHeightPx?.let { st.minHeight = CssLength(it, CssUnit.PX) }
        payload.maxWidthPx?.let { st.maxWidth = CssLength(it, CssUnit.PX) }
        payload.maxHeightPx?.let { st.maxHeight = CssLength(it, CssUnit.PX) }
        payload.paddingTopPx?.let { st.paddingTop = CssLength(it, CssUnit.PX) }
        payload.paddingRightPx?.let { st.paddingRight = CssLength(it, CssUnit.PX) }
        payload.paddingBottomPx?.let { st.paddingBottom = CssLength(it, CssUnit.PX) }
        payload.paddingLeftPx?.let { st.paddingLeft = CssLength(it, CssUnit.PX) }
        payload.marginTopPx?.let { st.marginTop = CssLength(it, CssUnit.PX) }
        payload.marginRightPx?.let { st.marginRight = CssLength(it, CssUnit.PX) }
        payload.marginBottomPx?.let { st.marginBottom = CssLength(it, CssUnit.PX) }
        payload.marginLeftPx?.let { st.marginLeft = CssLength(it, CssUnit.PX) }
        payload.gapPx?.let { st.gap = CssLength(it, CssUnit.PX) }
        payload.flexGrow?.let { st.flexGrow = it }
        payload.flexShrink?.let { st.flexShrink = it }
        payload.flexDirection?.let { name -> FlexDirection.entries.firstOrNull { it.name == name }?.let { st.flexDirection = it } }
        payload.flexWrap?.let { name -> FlexWrap.entries.firstOrNull { it.name == name }?.let { st.flexWrap = it } }
        payload.justifyContent?.let { name -> JustifyContent.entries.firstOrNull { it.name == name }?.let { st.justifyContent = it } }
        payload.alignItems?.let { name -> AlignItems.entries.firstOrNull { it.name == name }?.let { st.alignItems = it } }
        payload.alignSelf?.let { name -> AlignSelf.entries.firstOrNull { it.name == name }?.let { st.alignSelf = it } }
        payload.display?.let { name -> CssDisplay.entries.firstOrNull { it.name == name }?.let { st.display = it } }
        payload.position?.let { name -> CssPosition.entries.firstOrNull { it.name == name }?.let { st.position = it } }
        payload.overflowX?.let { name -> OverflowBehavior.entries.firstOrNull { it.name == name }?.let { st.overflowX = it } }
        payload.overflowY?.let { name -> OverflowBehavior.entries.firstOrNull { it.name == name }?.let { st.overflowY = it } }
        payload.opacity?.let { st.opacity = it }
        payload.zIndex?.let { st.zIndex = it }
        payload.backgroundColorArgb?.let { st.backgroundColor = argbToRgba(it) }
        payload.textColorArgb?.let { st.color = argbToRgba(it) }
        payload.borderColorArgb?.let { st.borderColor = argbToRgba(it) }
        payload.borderWidthPx?.let { st.borderWidth = CssEdgeLengths(CssLength(it, CssUnit.PX)) }
        payload.borderRadiusPx?.let { st.borderRadius = CssCornerRadii(CssLength(it, CssUnit.PX)) }
        payload.fontSizePx?.let { st.fontSize = CssLength(it, CssUnit.PX) }
        payload.fontWeightNumeric?.let { st.fontWeightNumeric = it }
        payload.textAlign?.let { name -> TextAlignment.entries.firstOrNull { it.name == name }?.let { st.textAlign = it } }

        val baseSpec = payload.styledBaseVisuals?.toStyledVisualSpec()
        val hoverSpec = payload.styledHoverVisuals?.toStyledVisualSpec()
        val focusSpec = payload.styledFocusVisuals?.toStyledVisualSpec()
        val activeSpec = payload.styledActiveVisuals?.toStyledVisualSpec()
        val disabledSpec = payload.styledDisabledVisuals?.toStyledVisualSpec()

        GenericUiThreading.runOnUi {
            val impl = target.nativeImpl
            when (target) {
                is StyledContainer -> if (baseSpec != null) {
                    (impl as? StyledContainerNativeImpl<*>)?.setStyledVisuals(baseSpec)
                }
                is StyledComponent -> (impl as? StyledComponentNativeImpl<*>)?.let { sc ->
                    if (baseSpec != null) sc.setStyledVisuals(baseSpec)
                    if (hoverSpec != null) sc.setHoverVisuals(hoverSpec)
                    if (focusSpec != null) sc.setFocusVisuals(focusSpec)
                    if (activeSpec != null) sc.setActiveVisuals(activeSpec)
                    if (disabledSpec != null) sc.setDisabledVisuals(disabledSpec)
                }
                is StyledButton -> (impl as? StyledButtonNativeImpl<*>)?.let { sb ->
                    if (baseSpec != null) sb.setBaseVisuals(baseSpec)
                    if (hoverSpec != null) sb.setHoverVisuals(hoverSpec)
                    if (focusSpec != null) sb.setFocusVisuals(focusSpec)
                    if (activeSpec != null) sb.setActiveVisuals(activeSpec)
                    if (disabledSpec != null) sb.setDisabledVisuals(disabledSpec)
                }
                is StyledTextField -> (impl as? StyledTextInputNativeImpl<*>)?.let { stf ->
                    if (baseSpec != null) stf.setBaseVisuals(baseSpec)
                    if (hoverSpec != null) stf.setHoverVisuals(hoverSpec)
                    if (focusSpec != null) stf.setFocusVisuals(focusSpec)
                    if (activeSpec != null) stf.setActiveVisuals(activeSpec)
                    if (disabledSpec != null) stf.setDisabledVisuals(disabledSpec)
                }
            }
        }
    }
}
