package com.nexustools.genericui.ext.remote.protocol

import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer

/**
 * Compact binary-serializable snapshot of [StyledVisualSpec] for `StyledContainer`,
 * `StyledButton`, `StyledComponent`, and `StyledTextField`/`StyledTextArea`.
 */
data class RemoteStyledVisualsSnapshot(
    val backgroundColorArgb: Int? = null,
    val textColorArgb: Int? = null,
    val borderColorArgb: Int? = null,
    val borderWidthPx: Float? = null,
    val borderStyleName: String? = null,
    val borderRadiusPx: Float? = null,
    val opacity: Float? = null,
    val paddingTop: Int? = null,
    val paddingRight: Int? = null,
    val paddingBottom: Int? = null,
    val paddingLeft: Int? = null,
    val widthPx: Int? = null,
    val heightPx: Int? = null,
    val minWidthPx: Int? = null,
    val minHeightPx: Int? = null,
    val gapPx: Int? = null,
    val boxShadowColorArgb: Int? = null,
    val boxShadowBlurPx: Float? = null,
    val focusRingColorArgb: Int? = null,
    val focusRingWidthPx: Float? = null,
    val backdropBlurPx: Float? = null,
    val placeholderColorArgb: Int? = null,
    val fontSizePx: Float? = null,
    val fontFamily: String? = null,
    val fontWeightNumeric: Int? = null
) {
    fun toStyledVisualSpec(): StyledVisualSpec = StyledVisualSpec(
        backgroundColor = backgroundColorArgb?.let { argbToRgba(it) },
        textColor = textColorArgb?.let { argbToRgba(it) },
        borderColor = borderColorArgb?.let { argbToRgba(it) },
        borderWidthPx = borderWidthPx,
        borderStyle = borderStyleName?.let { name -> CssBorderStyle.entries.firstOrNull { it.name == name } },
        borderRadiusPx = borderRadiusPx,
        opacity = opacity,
        padding = if (paddingTop != null && paddingRight != null && paddingBottom != null && paddingLeft != null) {
            EdgeInsets(top = paddingTop, right = paddingRight, bottom = paddingBottom, left = paddingLeft)
        } else {
            null
        },
        widthPx = widthPx,
        heightPx = heightPx,
        minWidthPx = minWidthPx,
        minHeightPx = minHeightPx,
        gapPx = gapPx,
        boxShadowColor = boxShadowColorArgb?.let { argbToRgba(it) },
        boxShadowBlurPx = boxShadowBlurPx,
        focusRingColor = focusRingColorArgb?.let { argbToRgba(it) },
        focusRingWidthPx = focusRingWidthPx,
        backdropBlurPx = backdropBlurPx,
        placeholderColor = placeholderColorArgb?.let { argbToRgba(it) },
        fontSizePx = fontSizePx,
        fontFamily = fontFamily,
        fontWeightNumeric = fontWeightNumeric
    )

    fun writeTo(writer: WritableByteBuffer) {
        RemoteBinaryCodecHelpers.writeNullableInt(writer, backgroundColorArgb)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, textColorArgb)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, borderColorArgb)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, borderWidthPx)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, borderStyleName)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, borderRadiusPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, opacity)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, paddingTop)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, paddingRight)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, paddingBottom)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, paddingLeft)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, widthPx)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, heightPx)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, minWidthPx)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, minHeightPx)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, gapPx)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, boxShadowColorArgb)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, boxShadowBlurPx)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, focusRingColorArgb)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, focusRingWidthPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, backdropBlurPx)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, placeholderColorArgb)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, fontSizePx)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, fontFamily)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, fontWeightNumeric)
    }

    companion object {
        private fun argbToRgba(argb: Int): RgbaColor = RgbaColor(
            r = (argb ushr 16) and 0xFF,
            g = (argb ushr 8) and 0xFF,
            b = argb and 0xFF,
            a = (argb ushr 24) and 0xFF
        )

        fun fromStyledVisualSpec(spec: StyledVisualSpec): RemoteStyledVisualsSnapshot =
            RemoteStyledVisualsSnapshot(
                backgroundColorArgb = spec.backgroundColor?.toArgbInt(),
                textColorArgb = spec.textColor?.toArgbInt(),
                borderColorArgb = spec.borderColor?.toArgbInt(),
                borderWidthPx = spec.borderWidthPx,
                borderStyleName = spec.borderStyle?.name,
                borderRadiusPx = spec.borderRadiusPx,
                opacity = spec.opacity,
                paddingTop = spec.padding?.top,
                paddingRight = spec.padding?.right,
                paddingBottom = spec.padding?.bottom,
                paddingLeft = spec.padding?.left,
                widthPx = spec.widthPx,
                heightPx = spec.heightPx,
                minWidthPx = spec.minWidthPx,
                minHeightPx = spec.minHeightPx,
                gapPx = spec.gapPx,
                boxShadowColorArgb = spec.boxShadowColor?.toArgbInt(),
                boxShadowBlurPx = spec.boxShadowBlurPx,
                focusRingColorArgb = spec.focusRingColor?.toArgbInt(),
                focusRingWidthPx = spec.focusRingWidthPx,
                backdropBlurPx = spec.backdropBlurPx,
                placeholderColorArgb = spec.placeholderColor?.toArgbInt(),
                fontSizePx = spec.fontSizePx,
                fontFamily = spec.fontFamily,
                fontWeightNumeric = spec.fontWeightNumeric
            )

        fun readFrom(reader: ReadableByteBuffer): RemoteStyledVisualsSnapshot =
            RemoteStyledVisualsSnapshot(
                backgroundColorArgb = RemoteBinaryCodecHelpers.readNullableInt(reader),
                textColorArgb = RemoteBinaryCodecHelpers.readNullableInt(reader),
                borderColorArgb = RemoteBinaryCodecHelpers.readNullableInt(reader),
                borderWidthPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                borderStyleName = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                borderRadiusPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                opacity = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                paddingTop = RemoteBinaryCodecHelpers.readNullableInt(reader),
                paddingRight = RemoteBinaryCodecHelpers.readNullableInt(reader),
                paddingBottom = RemoteBinaryCodecHelpers.readNullableInt(reader),
                paddingLeft = RemoteBinaryCodecHelpers.readNullableInt(reader),
                widthPx = RemoteBinaryCodecHelpers.readNullableInt(reader),
                heightPx = RemoteBinaryCodecHelpers.readNullableInt(reader),
                minWidthPx = RemoteBinaryCodecHelpers.readNullableInt(reader),
                minHeightPx = RemoteBinaryCodecHelpers.readNullableInt(reader),
                gapPx = RemoteBinaryCodecHelpers.readNullableInt(reader),
                boxShadowColorArgb = RemoteBinaryCodecHelpers.readNullableInt(reader),
                boxShadowBlurPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                focusRingColorArgb = RemoteBinaryCodecHelpers.readNullableInt(reader),
                focusRingWidthPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                backdropBlurPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                placeholderColorArgb = RemoteBinaryCodecHelpers.readNullableInt(reader),
                fontSizePx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                fontFamily = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                fontWeightNumeric = RemoteBinaryCodecHelpers.readNullableInt(reader)
            )
    }
}
