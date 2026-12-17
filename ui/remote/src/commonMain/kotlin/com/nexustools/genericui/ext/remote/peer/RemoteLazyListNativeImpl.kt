package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.lazy.LazyListNativeImpl

/**
 * Server-side [LazyListNativeImpl].
 */
internal class RemoteLazyListNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.LAZY_LIST,
    componentClassPrefix = "",
    htmlTag = "genericui:lazylist",
    session = session
), LazyListNativeImpl<String> {

    private var onViewportScrollChangedListener: ((Float, Float) -> Unit)? = null

    override fun setOrientation(orientation: Orientation) {
        emitProps(RemotePropEntry.ofString("orientation", orientation.name))
    }

    override fun setItemCount(count: Int, itemFactory: (index: Int) -> NativeImpl<*>) {
        emitProps(RemotePropEntry.ofInt("itemCount", count))
    }

    override fun notifyItemRangeChanged(startIndex: Int, count: Int) {
        emitProps(
            RemotePropEntry.ofInt("rangeChangedStart", startIndex),
            RemotePropEntry.ofInt("rangeChangedCount", count)
        )
    }

    override fun scrollToIndex(index: Int) {
        emitProps(RemotePropEntry.ofInt("scrollToIndex", index))
    }

    override fun setEstimatedItemExtent(extentPx: Float, overscanItems: Int) {
        emitProps(
            RemotePropEntry.ofFloat("estimatedItemExtentPx", extentPx),
            RemotePropEntry.ofInt("overscanItems", overscanItems)
        )
    }

    override fun updateViewportMetrics(
        scrollOffsetPx: Float,
        viewportExtentPx: Float,
        firstActiveIndex: Int,
        lastActiveIndex: Int,
        leadingSpacerPx: Float,
        trailingSpacerPx: Float,
        totalContentExtentPx: Float
    ) {
        emitProps(
            RemotePropEntry.ofFloat("scrollOffsetPx", scrollOffsetPx),
            RemotePropEntry.ofFloat("viewportExtentPx", viewportExtentPx),
            RemotePropEntry.ofInt("firstActiveIndex", firstActiveIndex),
            RemotePropEntry.ofInt("lastActiveIndex", lastActiveIndex),
            RemotePropEntry.ofFloat("leadingSpacerPx", leadingSpacerPx),
            RemotePropEntry.ofFloat("trailingSpacerPx", trailingSpacerPx),
            RemotePropEntry.ofFloat("totalContentExtentPx", totalContentExtentPx)
        )
    }

    override fun setOnViewportScrollChanged(listener: ((scrollOffsetPx: Float, viewportExtentPx: Float) -> Unit)?) {
        onViewportScrollChangedListener = listener
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        if (event.eventKind == RemoteEventKind.SCROLL) {
            onViewportScrollChangedListener?.invoke(event.y, event.height.toFloat().coerceAtLeast(1f))
            super.handleSpecificEvent(event)
        } else {
            super.handleSpecificEvent(event)
        }
    }
}
