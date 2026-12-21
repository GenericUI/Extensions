package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.enums.bootstrap.*
import com.nexustools.genericui.enums.css.*
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferCompositeOperation
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.*
import com.nexustools.genericui.style.gradient.Gradient.Gradient
import kotlin.math.roundToInt

/**
 * Resolved visual style snapshot for an [AlienWidgetNode] on a given frame after combining:
 * 1. Inherited CSS custom properties (`--bs-*`) and inherited typography/color/shadow properties,
 * 2. Browser-identical Bootstrap 5.3 component defaults (`btn`, `form-control`, `card`, `alert`, `badge`, `nav-tabs`, etc.),
 * 3. `BootstrapStyleSnapshot` enums (`BootstrapType`, `BootstrapSize`, `BorderRadiusStyle`, `ShadowElevation`, etc.),
 * 4. Custom CSS/SASS `ComputedStyle` rules, inline `ComponentStyle`, and interactive `:hover` / `:focus` / `:active` / `:disabled` states, and
 * 5. Active CSS transition/keyframe interpolations (`AlienTransitionAnimator`).
 */
data class AlienResolvedVisualStyle(
    val backgroundColor: RgbaColor = RgbaColor.TRANSPARENT,
    val backgroundGradient: Gradient? = null,
    val extraBackgroundGradients: List<Gradient> = emptyList(),
    val maskImageBuffer: ImageBuffer? = null,
    val backgroundImage: CssBackgroundImage? = null,
    var backgroundImageUrl: String? = null,
    var backgroundRepeat: String = "repeat",
    var backgroundPosition: String = "center",
    var backgroundSize: String = "auto",
    val backgroundClip: CssBackgroundClip = CssBackgroundClip.BORDER_BOX,
    val backgroundOrigin: CssBackgroundOrigin = CssBackgroundOrigin.PADDING_BOX,
    val backgroundAttachment: CssBackgroundAttachment = CssBackgroundAttachment.SCROLL,
    val textColor: RgbaColor = AlienBootstrapThemeTokens.BODY_COLOR_LIGHT,
    val accentColor: RgbaColor = AlienBootstrapThemeTokens.PRIMARY,
    val borderColor: RgbaColor = RgbaColor.TRANSPARENT,
    val borderWidthPx: Float = 0f,
    val borderStyle: String = "solid",
    val borderRadiusPx: Float = 0f,
    val borderRadiusPercent: Float? = null,
    val cornerRadii: CssCornerRadii? = null,
    val fontSizePx: Float = AlienBootstrapThemeTokens.BASE_FONT_SIZE_PX,
    val fontFamily: String = AlienBootstrapThemeTokens.DEFAULT_FONT_FAMILY,
    val fontWeight: Int = 400,
    val italic: Boolean = false,
    val lineHeightPx: Float? = null,
    val lineHeightMultiplier: Float? = null,
    val letterSpacingPx: Float = 0f,
    val textAlign: String = "left",
    val textDecoration: CssTextDecoration = CssTextDecoration.NONE,
    val textTransform: String = "none",
    val textOverflow: String = "clip",
    val whiteSpace: String = "normal",
    val wordBreak: CssWordBreak = CssWordBreak.NORMAL,
    val verticalAlign: CssVerticalAlign = CssVerticalAlign.BASELINE,
    val opacity: Float = 1.0f,
    val boxShadowCss: String? = null,
    val boxShadowList: CssShadowList? = null,
    val textShadowCss: String? = null,
    val textShadow: CssShadow? = null,
    val focusRingColor: RgbaColor? = null,
    val focusRingSpreadPx: Float = 0f,
    val padding: EdgeInsets = EdgeInsets.ZERO,
    val margin: EdgeInsets = EdgeInsets.ZERO,
    val marginLeftAuto: Boolean = false,
    val marginRightAuto: Boolean = false,
    val marginTopAuto: Boolean = false,
    val marginBottomAuto: Boolean = false,
    val paddingTopPercent: Float? = null,
    val paddingRightPercent: Float? = null,
    val paddingBottomPercent: Float? = null,
    val paddingLeftPercent: Float? = null,
    val paddingTopCalc: CssLength? = null,
    val paddingRightCalc: CssLength? = null,
    val paddingBottomCalc: CssLength? = null,
    val paddingLeftCalc: CssLength? = null,
    val marginTopPercent: Float? = null,
    val marginRightPercent: Float? = null,
    val marginBottomPercent: Float? = null,
    val marginLeftPercent: Float? = null,
    val marginTopCalc: CssLength? = null,
    val marginRightCalc: CssLength? = null,
    val marginBottomCalc: CssLength? = null,
    val marginLeftCalc: CssLength? = null,
    val wordSpacingPx: Float = 0f,
    val lineClamp: Int? = null,
    val mixBlendMode: ImageBufferCompositeOperation = ImageBufferCompositeOperation.SOURCE_OVER,
    val isolationIsolate: Boolean = false,
    val display: String = "block",
    val visible: Boolean = true,
    val position: String = "static",
    val leftCss: String? = null,
    val topCss: String? = null,
    val rightCss: String? = null,
    val bottomCss: String? = null,
    val widthCss: String? = null,
    val heightCss: String? = null,
    val minWidthCss: String? = null,
    val minHeightCss: String? = null,
    val maxWidthCss: String? = null,
    val maxHeightCss: String? = null,
    val boxSizing: CssBoxSizing = CssBoxSizing.BORDER_BOX,
    val aspectRatio: Float? = null,
    val objectFit: ObjectFit = ObjectFit.FILL,
    val overflow: OverflowBehavior = OverflowBehavior.VISIBLE,
    val overflowX: OverflowBehavior = OverflowBehavior.VISIBLE,
    val overflowY: OverflowBehavior = OverflowBehavior.VISIBLE,
    val flexDirection: FlexDirection = FlexDirection.ROW,
    val flexWrap: FlexWrap = FlexWrap.NOWRAP,
    val justifyContent: JustifyContent = JustifyContent.START,
    val alignItems: AlignItems = AlignItems.STRETCH,
    val alignSelf: AlignSelf = AlignSelf.AUTO,
    val alignContent: CssAlignContent = CssAlignContent.STRETCH,
    val flexGrow: Float = 0f,
    val flexShrink: Float = 1f,
    val flexBasisCss: String? = null,
    val gapPx: Float = 0f,
    val rowGapPx: Float = 0f,
    val columnGapPx: Float = 0f,
    val floatMode: String = "none",
    val clearMode: String = "none",
    val cursor: CssCursorValue = CssCursor.DEFAULT,
    val userSelect: CssUserSelect = CssUserSelect.AUTO,
    val transform: CssTransform = CssTransform.IDENTITY,
    val filter: CssFilter? = null,
    val backdropFilter: CssFilter? = null,
    val zIndex: Int = 0,
    val pointerEventsEnabled: Boolean = true,
    val darkTheme: Boolean = false,
    val borderTopWidthPx: Float = borderWidthPx,
    val borderRightWidthPx: Float = borderWidthPx,
    val borderBottomWidthPx: Float = borderWidthPx,
    val borderLeftWidthPx: Float = borderWidthPx,
    val borderTopColor: RgbaColor = borderColor,
    val borderRightColor: RgbaColor = borderColor,
    val borderBottomColor: RgbaColor = borderColor,
    val borderLeftColor: RgbaColor = borderColor,
    val borderTopStyle: String = borderStyle,
    val borderRightStyle: String = borderStyle,
    val borderBottomStyle: String = borderStyle,
    val borderLeftStyle: String = borderStyle,
    val outlineWidthPx: Float = 0f,
    val outlineStyle: String = "none",
    val outlineColor: RgbaColor = RgbaColor.TRANSPARENT,
    val outlineOffsetPx: Float = 0f,
    val order: Int = 0,
    val textIndentPx: Float = 0f,
    val listStyleType: String = "disc",
    val content: String? = null,
    val borderCollapse: String = "separate",
    val borderSpacingPx: Float = 2f,
    val transformOriginXPercent: Float = 50f,
    val transformOriginYPercent: Float = 50f,
    val transformOriginXPxOffset: Float? = null,
    val transformOriginYPxOffset: Float? = null,
    val gridTemplateColumns: CssGridTrackList? = null,
    val gridTemplateRows: CssGridTrackList? = null,
    val gridTemplateAreas: CssGridTemplateAreas? = null,
    val gridArea: CssGridArea? = null,
    val gridColumn: CssGridPlacement? = null,
    val gridColumnStart: CssGridLine? = null,
    val gridColumnEnd: CssGridLine? = null,
    val gridRow: CssGridPlacement? = null,
    val gridRowStart: CssGridLine? = null,
    val gridRowEnd: CssGridLine? = null,
    val gridAutoFlow: CssGridAutoFlow = CssGridAutoFlow.ROW,
    val gridAutoRows: CssGridTrackList? = null,
    val gridAutoColumns: CssGridTrackList? = null,
    val justifyItems: CssJustifyItems = CssJustifyItems.STRETCH,
    val justifySelf: CssJustifySelf = CssJustifySelf.AUTO,
    val animations: List<CssAnimationSpec> = emptyList(),
    val customProperties: Map<String, String> = emptyMap(),
    val beforeStyle: AlienResolvedVisualStyle? = null,
    val afterStyle: AlienResolvedVisualStyle? = null,
    val viewportWidthPx: Float = 1280f,
    val viewportHeightPx: Float = 800f,
    val rootFontSizePx: Float = 16f
) {
    fun hasPercentagePadding(): Boolean =
        paddingTopPercent != null ||
            paddingRightPercent != null ||
            paddingBottomPercent != null ||
            paddingLeftPercent != null ||
            paddingTopCalc != null ||
            paddingRightCalc != null ||
            paddingBottomCalc != null ||
            paddingLeftCalc != null

    fun hasPercentageMargin(): Boolean =
        marginTopPercent != null ||
            marginRightPercent != null ||
            marginBottomPercent != null ||
            marginLeftPercent != null ||
            marginTopCalc != null ||
            marginRightCalc != null ||
            marginBottomCalc != null ||
            marginLeftCalc != null

    fun resolvePadding(containingBlockWidth: Int): EdgeInsets {
        if (!hasPercentagePadding()) return padding
        val cb = containingBlockWidth.coerceAtLeast(0)
        fun resolveCalc(len: CssLength?): Int? = len?.resolvePx(
            referencePx = cb.toFloat(),
            rootFontSizePx = rootFontSizePx,
            parentFontSizePx = fontSizePx,
            viewportWidthPx = viewportWidthPx,
            viewportHeightPx = viewportHeightPx
        )?.roundToInt()?.coerceAtLeast(0)
        return EdgeInsets(
            top = resolveCalc(paddingTopCalc) ?: paddingTopPercent?.let { (cb * it / 100f).roundToInt().coerceAtLeast(0) } ?: padding.top,
            right = resolveCalc(paddingRightCalc) ?: paddingRightPercent?.let { (cb * it / 100f).roundToInt().coerceAtLeast(0) } ?: padding.right,
            bottom = resolveCalc(paddingBottomCalc) ?: paddingBottomPercent?.let { (cb * it / 100f).roundToInt().coerceAtLeast(0) } ?: padding.bottom,
            left = resolveCalc(paddingLeftCalc) ?: paddingLeftPercent?.let { (cb * it / 100f).roundToInt().coerceAtLeast(0) } ?: padding.left
        )
    }

    fun resolveMargin(containingBlockWidth: Int): EdgeInsets {
        if (!hasPercentageMargin()) return margin
        val cb = containingBlockWidth.coerceAtLeast(0)
        fun resolveCalc(len: CssLength?): Int? = len?.resolvePx(
            referencePx = cb.toFloat(),
            rootFontSizePx = rootFontSizePx,
            parentFontSizePx = fontSizePx,
            viewportWidthPx = viewportWidthPx,
            viewportHeightPx = viewportHeightPx
        )?.roundToInt()
        return EdgeInsets(
            top = resolveCalc(marginTopCalc) ?: marginTopPercent?.let { (cb * it / 100f).roundToInt() } ?: margin.top,
            right = resolveCalc(marginRightCalc) ?: marginRightPercent?.let { (cb * it / 100f).roundToInt() } ?: margin.right,
            bottom = resolveCalc(marginBottomCalc) ?: marginBottomPercent?.let { (cb * it / 100f).roundToInt() } ?: margin.bottom,
            left = resolveCalc(marginLeftCalc) ?: marginLeftPercent?.let { (cb * it / 100f).roundToInt() } ?: margin.left
        )
    }
}
