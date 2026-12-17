package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.core.AbstractContainerNativeImpl
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationKind
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationMessage
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge

/**
 * Base server-side [AbstractContainerNativeImpl] synchronizing structural container child
 * mutations and overflow/scroll state over the remote protocol.
 */
internal open class RemoteBaseContainerNativeImpl(
    componentId: String,
    kind: RemoteComponentKind,
    componentClassPrefix: String,
    htmlTag: String,
    session: RemoteServerSessionBridge,
    initialProps: List<RemotePropEntry> = emptyList()
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = kind,
    componentClassPrefix = componentClassPrefix,
    htmlTag = htmlTag,
    session = session,
    initialProps = initialProps
), AbstractContainerNativeImpl<String> {

    private val _childrenIds = mutableListOf<String>()
    val childrenIds: List<String> get() = _childrenIds

    private var scrollXState: Int = 0
    private var scrollYState: Int = 0
    private var onScrollListener: ((Int, Int) -> Unit)? = null

    protected fun resolveRemoteId(impl: NativeImpl<*>): String =
        (impl as? RemoteBaseNativeImpl)?.componentId ?: impl.nativeWidget.toString()

    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {
        val childId = resolveRemoteId(childImpl)
        _childrenIds.remove(childId)
        val insertIndex = if (index in 0.._childrenIds.size) {
            _childrenIds.add(index, childId)
            index
        } else {
            _childrenIds.add(childId)
            -1
        }
        onChildAttached(childId, insertIndex)
    }

    protected open fun onChildAttached(childId: String, index: Int) {
        session.send(
            RemoteTreeMutationMessage(
                mutationKind = RemoteTreeMutationKind.ADD_CHILD,
                parentId = componentId,
                childId = childId,
                index = index
            )
        )
    }

    override fun removeChildNative(childImpl: NativeImpl<*>) {
        val childId = resolveRemoteId(childImpl)
        _childrenIds.remove(childId)
        session.send(
            RemoteTreeMutationMessage(
                mutationKind = RemoteTreeMutationKind.REMOVE_CHILD,
                parentId = componentId,
                childId = childId
            )
        )
    }

    override fun clearChildrenNative() {
        _childrenIds.clear()
        session.send(
            RemoteTreeMutationMessage(
                mutationKind = RemoteTreeMutationKind.CLEAR_CHILDREN,
                parentId = componentId
            )
        )
    }

    override fun syncOverflowPolicy(overflowX: OverflowBehavior, overflowY: OverflowBehavior) {
        emitProps(
            RemotePropEntry.ofString("overflowX", overflowX.name),
            RemotePropEntry.ofString("overflowY", overflowY.name)
        )
    }

    override fun setScrollPosition(x: Int, y: Int, smooth: Boolean) {
        scrollXState = x
        scrollYState = y
        emitProps(
            RemotePropEntry.ofInt("scrollX", x),
            RemotePropEntry.ofInt("scrollY", y),
            RemotePropEntry.ofBoolean("scrollSmooth", smooth)
        )
    }

    override fun getScrollX(): Int = scrollXState
    override fun getScrollY(): Int = scrollYState

    override fun setOnScroll(listener: ((scrollX: Int, scrollY: Int) -> Unit)?) {
        onScrollListener = listener
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        if (event.eventKind == RemoteEventKind.SCROLL) {
            scrollXState = event.x.toInt()
            scrollYState = event.y.toInt()
            onScrollListener?.invoke(scrollXState, scrollYState)
        }
    }
}
