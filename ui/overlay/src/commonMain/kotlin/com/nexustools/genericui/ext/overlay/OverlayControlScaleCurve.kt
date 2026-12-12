package com.nexustools.genericui.ext.overlay

import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Concave saturation curve for scaling overlay controls proportionally to container bounds
 * while enforcing strict ceilings so controls remain ergonomic on phones, larger on tablets, and
 * never oversized on large monitors or TVs.
 */
object OverlayControlScaleCurve {

    private const val REFERENCE_FLOOR_DP: Float = 180f
    private const val CURVE_KNEE_DP: Double = 200.0
    private const val CURVE_DECAY_DP: Double = 260.0
    private const val DEFAULT_REFERENCE_ASPECT_RATIO: Float = 16f / 9f

    fun compute(
        containerWidthDp: Int,
        containerHeightDp: Int,
        isTouchPrimary: Boolean = true,
        referenceAspectRatio: Float? = null
    ): OverlayScaledMetrics {
        val safeW = containerWidthDp.coerceAtLeast(1)
        val safeH = containerHeightDp.coerceAtLeast(1)
        val effectiveAspectRatio = referenceAspectRatio
            ?.takeIf { it.isFinite() && it > 0.01f }
            ?: DEFAULT_REFERENCE_ASPECT_RATIO
        val refHeight = min(safeH.toFloat(), safeW.toFloat() / effectiveAspectRatio)

        val curveT = if (refHeight >= REFERENCE_FLOOR_DP) {
            val excess = (refHeight.toDouble() - CURVE_KNEE_DP).coerceAtLeast(0.0)
            (1.0 - exp(-excess / CURVE_DECAY_DP)).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
        val compactGuard = if (refHeight < REFERENCE_FLOOR_DP) {
            (refHeight / REFERENCE_FLOOR_DP).coerceIn(0.68f, 1f)
        } else {
            1f
        }

        fun lerpInt(minVal: Float, maxVal: Float): Int =
            ((minVal + (maxVal - minVal) * curveT) * compactGuard).roundToInt().coerceAtLeast(1)

        fun lerpFloat(minVal: Float, maxVal: Float): Float =
            ((minVal + (maxVal - minVal) * curveT) * compactGuard)

        return if (isTouchPrimary) {
            OverlayScaledMetrics(
                containerWidthDp = safeW,
                containerHeightDp = safeH,
                referenceHeightDp = refHeight,
                scaleFactor = curveT,
                circleButtonDp = lerpInt(42f, 56f),
                pillHeightDp = lerpInt(40f, 54f),
                pillInnerButtonDp = lerpInt(34f, 46f),
                secondaryButtonDp = lerpInt(52f, 72f),
                primaryButtonDp = lerpInt(64f, 88f),
                captionFontSizePx = lerpFloat(13.0f, 17.0f),
                titleFontSizePx = lerpFloat(14.5f, 20.0f),
                subtitleFontSizePx = lerpFloat(12.0f, 15.5f),
                statusFontSizePx = lerpFloat(11.0f, 14.0f),
                topActionGapDp = lerpInt(8f, 12f),
                primaryClusterGapDp = lerpInt(22f, 40f),
                rightPillGapDp = lerpInt(4f, 8f),
                pillHorizontalPaddingDp = lerpInt(4f, 8f),
                captionPillHorizontalPaddingDp = lerpInt(12f, 18f),
                topBarPaddingVerticalDp = lerpInt(6f, 14f),
                topBarPaddingHorizontalDp = lerpInt(10f, 18f),
                bottomBarPaddingHorizontalDp = lerpInt(8f, 16f),
                feedbackFontSizePx = lerpFloat(15.0f, 22.0f),
                feedbackPaddingHorizontalDp = lerpInt(16f, 26f),
                feedbackPaddingVerticalDp = lerpInt(10f, 16f)
            )
        } else {
            OverlayScaledMetrics(
                containerWidthDp = safeW,
                containerHeightDp = safeH,
                referenceHeightDp = refHeight,
                scaleFactor = curveT,
                circleButtonDp = lerpInt(38f, 48f),
                pillHeightDp = lerpInt(38f, 46f),
                pillInnerButtonDp = lerpInt(30f, 38f),
                secondaryButtonDp = lerpInt(52f, 64f),
                primaryButtonDp = lerpInt(60f, 76f),
                captionFontSizePx = lerpFloat(12.0f, 15.0f),
                titleFontSizePx = lerpFloat(14.0f, 18.0f),
                subtitleFontSizePx = lerpFloat(11.5f, 14.5f),
                statusFontSizePx = lerpFloat(11.0f, 13.5f),
                topActionGapDp = lerpInt(8f, 10f),
                primaryClusterGapDp = lerpInt(20f, 32f),
                rightPillGapDp = lerpInt(4f, 6f),
                pillHorizontalPaddingDp = lerpInt(4f, 6f),
                captionPillHorizontalPaddingDp = lerpInt(12f, 16f),
                topBarPaddingVerticalDp = lerpInt(6f, 12f),
                topBarPaddingHorizontalDp = lerpInt(10f, 16f),
                bottomBarPaddingHorizontalDp = lerpInt(8f, 14f),
                feedbackFontSizePx = lerpFloat(14.0f, 19.0f),
                feedbackPaddingHorizontalDp = lerpInt(14f, 22f),
                feedbackPaddingVerticalDp = lerpInt(8f, 14f)
            )
        }
    }
}
