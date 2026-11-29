package com.nexustools.genericui.ext.remote.protocol

import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer

/**
 * Strongly-typed layout, Bootstrap enum, CSS computed style, and styled visuals payload
 * transmitted without raw CSS strings or rendered pixels.
 */
data class RemoteStylePayload(
    val widthPx: Float? = null,
    val widthPercent: Float? = null,
    val heightPx: Float? = null,
    val heightPercent: Float? = null,
    val minWidthPx: Float? = null,
    val minHeightPx: Float? = null,
    val maxWidthPx: Float? = null,
    val maxHeightPx: Float? = null,
    val paddingTopPx: Float? = null,
    val paddingRightPx: Float? = null,
    val paddingBottomPx: Float? = null,
    val paddingLeftPx: Float? = null,
    val marginTopPx: Float? = null,
    val marginRightPx: Float? = null,
    val marginBottomPx: Float? = null,
    val marginLeftPx: Float? = null,
    val gapPx: Float? = null,
    val flexGrow: Float? = null,
    val flexShrink: Float? = null,
    val flexDirection: String? = null,
    val flexWrap: String? = null,
    val justifyContent: String? = null,
    val alignItems: String? = null,
    val alignSelf: String? = null,
    val display: String? = null,
    val position: String? = null,
    val overflowX: String? = null,
    val overflowY: String? = null,
    val opacity: Float? = null,
    val zIndex: Int? = null,
    val backgroundColorArgb: Int? = null,
    val textColorArgb: Int? = null,
    val borderColorArgb: Int? = null,
    val borderWidthPx: Float? = null,
    val borderRadiusPx: Float? = null,
    val fontSizePx: Float? = null,
    val fontWeightNumeric: Int? = null,
    val textAlign: String? = null,
    val bootstrapType: String? = null,
    val bootstrapSize: String? = null,
    val bootstrapOutline: Boolean? = null,
    val bootstrapDisplay: String? = null,
    val bootstrapGap: String? = null,
    val bootstrapPadding: String? = null,
    val bootstrapMargin: String? = null,
    val bootstrapTextAlignment: String? = null,
    val styledBaseVisuals: RemoteStyledVisualsSnapshot? = null,
    val styledHoverVisuals: RemoteStyledVisualsSnapshot? = null,
    val styledFocusVisuals: RemoteStyledVisualsSnapshot? = null,
    val styledActiveVisuals: RemoteStyledVisualsSnapshot? = null,
    val styledDisabledVisuals: RemoteStyledVisualsSnapshot? = null
) {
    fun writeTo(writer: WritableByteBuffer) {
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, widthPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, widthPercent)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, heightPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, heightPercent)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, minWidthPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, minHeightPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, maxWidthPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, maxHeightPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, paddingTopPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, paddingRightPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, paddingBottomPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, paddingLeftPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, marginTopPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, marginRightPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, marginBottomPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, marginLeftPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, gapPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, flexGrow)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, flexShrink)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, flexDirection)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, flexWrap)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, justifyContent)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, alignItems)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, alignSelf)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, display)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, position)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, overflowX)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, overflowY)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, opacity)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, zIndex)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, backgroundColorArgb)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, textColorArgb)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, borderColorArgb)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, borderWidthPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, borderRadiusPx)
        RemoteBinaryCodecHelpers.writeNullableFloat(writer, fontSizePx)
        RemoteBinaryCodecHelpers.writeNullableInt(writer, fontWeightNumeric)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, textAlign)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, bootstrapType)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, bootstrapSize)
        RemoteBinaryCodecHelpers.writeNullableBoolean(writer, bootstrapOutline)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, bootstrapDisplay)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, bootstrapGap)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, bootstrapPadding)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, bootstrapMargin)
        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, bootstrapTextAlignment)

        writeNullableVisuals(writer, styledBaseVisuals)
        writeNullableVisuals(writer, styledHoverVisuals)
        writeNullableVisuals(writer, styledFocusVisuals)
        writeNullableVisuals(writer, styledActiveVisuals)
        writeNullableVisuals(writer, styledDisabledVisuals)
    }

    private fun writeNullableVisuals(writer: WritableByteBuffer, snap: RemoteStyledVisualsSnapshot?) {
        writer.writeBoolean(snap != null)
        snap?.writeTo(writer)
    }

    companion object {
        private fun readNullableVisuals(reader: ReadableByteBuffer): RemoteStyledVisualsSnapshot? =
            if (reader.nextBoolean()) RemoteStyledVisualsSnapshot.readFrom(reader) else null

        fun readFrom(reader: ReadableByteBuffer): RemoteStylePayload =
            RemoteStylePayload(
                widthPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                widthPercent = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                heightPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                heightPercent = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                minWidthPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                minHeightPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                maxWidthPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                maxHeightPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                paddingTopPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                paddingRightPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                paddingBottomPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                paddingLeftPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                marginTopPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                marginRightPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                marginBottomPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                marginLeftPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                gapPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                flexGrow = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                flexShrink = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                flexDirection = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                flexWrap = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                justifyContent = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                alignItems = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                alignSelf = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                display = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                position = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                overflowX = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                overflowY = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                opacity = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                zIndex = RemoteBinaryCodecHelpers.readNullableInt(reader),
                backgroundColorArgb = RemoteBinaryCodecHelpers.readNullableInt(reader),
                textColorArgb = RemoteBinaryCodecHelpers.readNullableInt(reader),
                borderColorArgb = RemoteBinaryCodecHelpers.readNullableInt(reader),
                borderWidthPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                borderRadiusPx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                fontSizePx = RemoteBinaryCodecHelpers.readNullableFloat(reader),
                fontWeightNumeric = RemoteBinaryCodecHelpers.readNullableInt(reader),
                textAlign = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                bootstrapType = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                bootstrapSize = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                bootstrapOutline = RemoteBinaryCodecHelpers.readNullableBoolean(reader),
                bootstrapDisplay = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                bootstrapGap = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                bootstrapPadding = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                bootstrapMargin = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                bootstrapTextAlignment = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                styledBaseVisuals = readNullableVisuals(reader),
                styledHoverVisuals = readNullableVisuals(reader),
                styledFocusVisuals = readNullableVisuals(reader),
                styledActiveVisuals = readNullableVisuals(reader),
                styledDisabledVisuals = readNullableVisuals(reader)
            )
    }
}
