package com.nexustools.genericui.ext.alien.impl

import com.nexustools.genericui.component.fragment.IFragment
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.media.Canvas2DNativeImpl
import kotlin.math.roundToInt

/**
 * Root host container implementation for an [com.nexustools.genericui.ext.alien.AlienContainer],
 * [com.nexustools.genericui.ext.alien.AlienFragment], [com.nexustools.genericui.ext.alien.AlienScrollFragment],
 * or [com.nexustools.genericui.ext.alien.AlienFragmentHostFragment] on System targets (`:desktop`, `:mobile`, `:swing`).
 *
 * Manages the two-layer hardware stack inside the host OS container (`hostContainerImpl`):
 * 1. **Underlay Layer (Below `Canvas2D`)**: Any [AlienUnderlayExtensionSlotNode]s (`UnalienContainer`
 *    or extension components such as `Canvas3D`, `VideoPlayer`, `WebView`) are attached
 *    to `hostContainerImpl` **before** (below) the `Canvas2D`.
 * 2. **Top `Canvas2D` Layer**: `session.canvas2D`'s native implementation is attached on top of the
 *    underlay layer, rendering all `*AlienImpl` widgets and cutting transparent holes over underlay
 *    slots with mouse/pointer passthrough.
 */
internal class AlienHostCanvasContainerAlienImpl(
    val alienRoot: AbstractContainer,
    val hostFactory: NativeFactory,
    val session: AlienRenderSession
) : ContainerAlienImpl(
    componentClassPrefix = alienRoot.componentClassPrefix,
    tagName = alienRoot.htmlTag,
    session = session,
    initialNode = session.rootNode
) {
    val hostContainerImpl: ContainerNativeImpl<*> =
        hostFactory.createContainer(alienRoot.componentClassPrefix, alienRoot.htmlTag)

    private var canvasNativeImpl: NativeImpl<*>? = null

    override val nativeWidget: Any?
        get() = hostContainerImpl.nativeWidget

    init {
        session.rootNode.ownerImpl = this
        session.rootNode.tagName = alienRoot.htmlTag
        if (!alienRoot.style.isEmpty()) {
            session.rootNode.inlineComponentStyle = alienRoot.style
        }
        alienRoot.computedStyle?.let { session.rootNode.computedStyle = it }
        hostContainerImpl.setAttribute("alienHostContainer", "true")

        attachHostCanvasIfNeeded()

        // Attach any existing or newly registered underlay slots BELOW the Canvas2D (index 0)
        for (slot in session.underlaySlots) {
            hostContainerImpl.addChildNative(slot.wrappedNativeImpl, 0)
        }
        session.onUnderlaySlotRegistered = { slot ->
            hostContainerImpl.addChildNative(slot.wrappedNativeImpl, 0)
        }
        session.onUnderlaySlotUnregistered = { slot ->
            hostContainerImpl.removeChildNative(slot.wrappedNativeImpl)
        }
    }

    fun attachHostCanvasIfNeeded() {
        if (session.offscreenOnly) {
            val initialW = alienRoot.style.width?.resolvePx()?.roundToInt()
                ?: alienRoot.bounds.width.takeIf { it > 0 }
                ?: session.viewportWidth
            val initialH = alienRoot.style.height?.resolvePx()?.roundToInt()
                ?: alienRoot.bounds.height.takeIf { it > 0 }
                ?: session.viewportHeight
            if (initialW > 0 && initialH > 0) {
                session.resizeViewport(initialW, initialH)
                (alienRoot as? IFragment)?.onResize(initialW, initialH)
            }
            session.requestLayoutAndRepaint()
            return
        }
        if (canvasNativeImpl == null) {
            val cImpl = try {
                session.canvas2D.ensureNativeImpl()
            } catch (e: IllegalStateException) {
                val msg = e.message ?: ""
                if ("No Canvas2DNativeImpl provider registered" in msg ||
                    "No active NativeFactory" in msg
                ) {
                    null
                } else {
                    throw e
                }
            }
            canvasNativeImpl = cImpl
            if (cImpl != null) {
                cImpl.setAttribute("alienCanvas2D", "true")
                (cImpl as? Canvas2DNativeImpl<*>)?.setOnSurfaceResizedListener { w, h ->
                    session.resizeViewport(w, h)
                    (alienRoot as? IFragment)?.onResize(w, h)
                    session.requestLayoutAndRepaint()
                }
                hostContainerImpl.addChildNative(cImpl, -1)
            }
        }
        val initialW = alienRoot.style.width?.resolvePx()?.roundToInt()
            ?: alienRoot.bounds.width.takeIf { it > 0 }
            ?: session.viewportWidth
        val initialH = alienRoot.style.height?.resolvePx()?.roundToInt()
            ?: alienRoot.bounds.height.takeIf { it > 0 }
            ?: session.viewportHeight
        if (initialW > 0 && initialH > 0) {
            session.resizeViewport(initialW, initialH)
            (alienRoot as? IFragment)?.onResize(initialW, initialH)
        }
        session.requestLayoutAndRepaint()
    }

    override fun applyComponentStyle(style: com.nexustools.genericui.style.css.ComponentStyle) {
        super.applyComponentStyle(style)
        hostContainerImpl.applyComponentStyle(style)
        val w = style.width?.resolvePx()?.roundToInt()
        val h = style.height?.resolvePx()?.roundToInt()
        if (w != null && w > 0 && h != null && h > 0) {
            session.resizeViewport(w, h)
        }
    }

    override fun setVisible(visible: Boolean) {
        super.setVisible(visible)
        hostContainerImpl.setVisible(visible)
    }

    override fun dispose() {
        session.onUnderlaySlotRegistered = null
        session.onUnderlaySlotUnregistered = null
        canvasNativeImpl?.dispose()
        hostContainerImpl.dispose()
        super.dispose()
    }
}
