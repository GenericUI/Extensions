package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.component.dock.ToolPaletteItem
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.dock.ToolPaletteNativeImpl
import com.nexustools.genericui.style.color.RgbaColor

/**
 * Server-side [ToolPaletteNativeImpl].
 */
internal class RemoteToolPaletteNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.TOOL_PALETTE,
    componentClassPrefix = "",
    htmlTag = "genericui:toolpalette",
    session = session
), ToolPaletteNativeImpl<String> {

    private var onToolSelectedListener: ((String) -> Unit)? = null
    private var onColorsSwappedListener: ((RgbaColor, RgbaColor) -> Unit)? = null

    override fun setColumns(columns: Int) {
        emitProps(RemotePropEntry.ofInt("columns", columns))
    }

    override fun setTools(tools: List<ToolPaletteItem>, activeToolId: String?) {
        emitProps(
            RemotePropEntry.ofStringTriples(
                "tools",
                tools.map { Triple(it.id, it.name, it.iconSvgOrPath) }
            ),
            RemotePropEntry.ofString("activeToolId", activeToolId)
        )
    }

    override fun setActiveToolId(toolId: String?) {
        emitProps(RemotePropEntry.ofString("activeToolId", toolId))
    }

    override fun setForegroundColor(color: RgbaColor) {
        emitProps(RemotePropEntry.ofInt("foregroundColorArgb", color.toArgbInt()))
    }

    override fun setBackgroundColor(color: RgbaColor) {
        emitProps(RemotePropEntry.ofInt("backgroundColorArgb", color.toArgbInt()))
    }

    override fun setOnToolSelected(listener: ((String) -> Unit)?) {
        onToolSelectedListener = listener
    }

    override fun setOnColorsSwapped(listener: ((RgbaColor, RgbaColor) -> Unit)?) {
        onColorsSwappedListener = listener
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        when (event.eventKind) {
            RemoteEventKind.TOOL_SELECTED -> event.stringValue?.let { onToolSelectedListener?.invoke(it) }
            RemoteEventKind.COLORS_SWAPPED -> {
                val fg = event.intValue
                val bg = event.keyCode
                onColorsSwappedListener?.invoke(argbToRgba(fg), argbToRgba(bg))
            }
            else -> super.handleSpecificEvent(event)
        }
    }

    private fun argbToRgba(argb: Int): RgbaColor = RgbaColor(
        r = (argb ushr 16) and 0xFF,
        g = (argb ushr 8) and 0xFF,
        b = argb and 0xFF,
        a = (argb ushr 24) and 0xFF
    )
}
