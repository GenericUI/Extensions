package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ScrollViewNativeImpl
import kotlin.math.roundToInt

/**
 * Self-rendering scrollable [AlienFragment] (`AlienScrollFragment`) that combines the
 * `:extensions:alien` hardware-accelerated `Canvas2D` viewport with horizontal/vertical
 * scroll state (`scrollX`, `scrollY`), virtual content sizing, and scroll event callbacks.
 *
 * On `:web`, acts as a zero-overhead pass-through to the native DOM scrollable fragment container.
 */
abstract class AlienScrollFragment : AlienFragment(), IAlien {

    protected override val alienImplProvider: AlienImplProvider
        get() = super.alienImplProvider

    private var scrollXState: Int = 0
    private var scrollYState: Int = 0

    override val scrollX: Int
        get() = scrollXState

    override val scrollY: Int
        get() = scrollYState

    var contentWidth: Int = 0
        private set

    var contentHeight: Int = 0
        private set

    private var onScrollHandler: ((Int, Int) -> Unit)? = null

    init {
        htmlTag = "genericui:fragment"
        addClass("overflow-auto")
        addClass("scroll-fragment")
        onWheel = { wheel ->
            scrollTo(scrollX + wheel.deltaX.toInt(), scrollY + wheel.deltaY.toInt())
        }
    }

    fun setContentSize(width: Int, height: Int) {
        contentWidth = width.coerceAtLeast(0)
        contentHeight = height.coerceAtLeast(0)
        setAttribute("data-content-width", contentWidth.toString())
        setAttribute("data-content-height", contentHeight.toString())
        repaintAlien()
    }

    fun scrollTo(x: Int, y: Int) {
        val insets = alienImplProvider.renderSession?.rootNode?.scrollContentInsets ?: EdgeInsets.ZERO
        val rawViewW = (style.width?.resolvePx()?.roundToInt() ?: bounds.width.takeIf { it > 0 } ?: 0)
        val rawViewH = (style.height?.resolvePx()?.roundToInt() ?: bounds.height.takeIf { it > 0 } ?: 0)
        val viewW = if (rawViewW > 0) (rawViewW - insets.left.coerceAtLeast(0) - insets.right.coerceAtLeast(0)).coerceAtLeast(1) else 0
        val viewH = if (rawViewH > 0) (rawViewH - insets.top.coerceAtLeast(0) - insets.bottom.coerceAtLeast(0)).coerceAtLeast(1) else 0
        val maxScrollX = if (contentWidth > 0 && viewW > 0) {
            (contentWidth - viewW).coerceAtLeast(0)
        } else {
            Int.MAX_VALUE
        }
        val maxScrollY = if (contentHeight > 0 && viewH > 0) {
            (contentHeight - viewH).coerceAtLeast(0)
        } else {
            Int.MAX_VALUE
        }
        scrollXState = x.coerceIn(0, maxScrollX)
        scrollYState = y.coerceIn(0, maxScrollY)
        setAttribute("data-scroll-x", scrollX.toString())
        setAttribute("data-scroll-y", scrollY.toString())
        (nativeImpl as? ScrollViewNativeImpl<*>)?.scrollTo(scrollX, scrollY)
        alienImplProvider.renderSession?.let { session ->
            session.rootNode.scrollOffsetX = scrollX
            session.rootNode.scrollOffsetY = scrollY
            session.rootNode.markLayoutDirty()
            session.requestLayoutAndRepaint()
        }
        onScrollHandler?.invoke(scrollX, scrollY)
        repaintAlien()
    }

    fun scrollToBottom() {
        val insets = alienImplProvider.renderSession?.rootNode?.scrollContentInsets ?: EdgeInsets.ZERO
        val rawViewH = style.height?.resolvePx()?.roundToInt() ?: bounds.height.takeIf { it > 0 } ?: 600
        val viewH = (rawViewH - insets.top.coerceAtLeast(0) - insets.bottom.coerceAtLeast(0)).coerceAtLeast(1)
        val targetY = (contentHeight - viewH).coerceAtLeast(0)
        scrollTo(scrollX, targetY)
    }

    fun onScroll(handler: (Int, Int) -> Unit) {
        onScrollHandler = handler
    }

    protected override fun createNativeImpl(factory: NativeFactory): ContainerNativeImpl<*> {
        return alienImplProvider.createNativeImpl(factory) { f ->
            (f.createScrollView(htmlTag) as? ContainerNativeImpl<*>) ?: f.createContainer(componentClassPrefix, htmlTag)
        }.also {
            alienImplProvider.renderSession?.let { session ->
                session.rootNode.scrollOffsetX = scrollX
                session.rootNode.scrollOffsetY = scrollY
            }
        }
    }
}
