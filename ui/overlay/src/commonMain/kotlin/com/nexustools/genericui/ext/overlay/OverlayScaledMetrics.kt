package com.nexustools.genericui.ext.overlay

/**
 * Container-scaled pixel/dp dimensions, radii, spacing, and typography computed by
 * [OverlayControlScaleCurve].
 */
data class OverlayScaledMetrics(
    val containerWidthDp: Int,
    val containerHeightDp: Int,
    val referenceHeightDp: Float,
    val scaleFactor: Float,
    val circleButtonDp: Int,
    val pillHeightDp: Int,
    val pillInnerButtonDp: Int,
    val secondaryButtonDp: Int,
    val primaryButtonDp: Int,
    val captionFontSizePx: Float,
    val titleFontSizePx: Float,
    val subtitleFontSizePx: Float,
    val statusFontSizePx: Float,
    val topActionGapDp: Int,
    val primaryClusterGapDp: Int,
    val rightPillGapDp: Int,
    val pillHorizontalPaddingDp: Int,
    val captionPillHorizontalPaddingDp: Int,
    val topBarPaddingVerticalDp: Int,
    val topBarPaddingHorizontalDp: Int,
    val bottomBarPaddingHorizontalDp: Int,
    val feedbackFontSizePx: Float,
    val feedbackPaddingHorizontalDp: Int,
    val feedbackPaddingVerticalDp: Int
)
