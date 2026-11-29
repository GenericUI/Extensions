package com.nexustools.genericui.ext.alien.impl

import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.nativeimpl.layout.ScrollViewNativeImpl

/**
 * Self-rendered scrollable viewport (`ScrollViewAlienImpl`) implementing [ScrollViewNativeImpl].
 */
class ScrollViewAlienImpl(
    session: AlienRenderSession? = null,
    tagName: String = "div"
) : ContainerAlienImpl(
    componentClassPrefix = "overflow-auto",
    tagName = tagName,
    session = session
), ScrollViewNativeImpl<Any?> {

    init {
        node.inlineOverflowOverrideX = OverflowBehavior.AUTO
        node.inlineOverflowOverrideY = OverflowBehavior.AUTO
    }

    override fun scrollTo(x: Int, y: Int) {
        node.scrollTo(x, y, smooth = false)
    }

    override fun scrollToBottom() {
        val totalContentH = if (node.scrollHeight > 0) node.scrollHeight else node.children.sumOf { it.measuredSize.height }
        val viewH = if (node.viewportContentHeight > 0) node.viewportContentHeight else node.bounds.height
        val targetY = (totalContentH - viewH).coerceAtLeast(0)
        node.scrollTo(node.scrollOffsetX, targetY, smooth = false)
    }
}
