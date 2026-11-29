package com.nexustools.genericui.ext.canvas3d.overlay

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.FramePresentTarget
import com.nexustools.genericui.ext.canvas3d.Canvas3DExtension
import com.nexustools.genericui.ext.overlay.AbstractOverlay
import com.nexustools.genericui.ext.overlay.OverlayHostBox
import com.nexustools.genericui.style.css.CssLength
import kotlin.math.roundToInt

/**
 * Generic overlay host wrapping a 3D canvas surface ([Canvas3D] or any [AbstractComponent])
 * and extending [OverlayHostBox].
 *
 * Does not attach any default overlay unless an [AbstractOverlay] is explicitly provided via
 * [initialOverlay] or [attachOverlay].
 */
open class Canvas3DOverlayHost(
    val canvas: AbstractComponent,
    initialOverlay: AbstractOverlay? = null
) : OverlayHostBox(
    content = canvas,
    initialOverlay = null
) {

    /**
     * Returns [canvas] as a [Canvas3D] when hosting a unified 3D canvas, or `null` otherwise.
     */
    val canvas3D: Canvas3D?
        get() = canvas as? Canvas3D

    init {
        Canvas3DExtension.ensureStyleSheetRegistered()
        htmlTag = "genericui:canvas-3d-overlay-host"
        addClass("canvas-3d-overlay-host")
        canvas.addClass("canvas-3d-overlay-surface")
        overlayRoot.addClass("canvas-3d-overlay-root")
        if (canvas is FramePresentTarget) {
            bindToFramePresentTarget(canvas)
        }
        syncOverlayBoundsToCanvas()
        if (initialOverlay != null) {
            attachOverlay(initialOverlay)
        }
    }

    /**
     * Synchronizes [overlayRoot] and any attached [activeOverlay] dimensions to match [canvas].
     */
    fun syncOverlayBoundsToCanvas() {
        val w = canvas.style.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
        val h = canvas.style.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
        if (w != null && h != null) {
            syncWithTargetResize(w, h)
        } else {
            if (w != null) {
                overlayRoot.style.width = CssLength.px(w)
                overlay?.style?.width = CssLength.px(w)
            }
            if (h != null) {
                overlayRoot.style.height = CssLength.px(h)
                overlay?.style?.height = CssLength.px(h)
            }
        }
    }

    /**
     * Resizes both the underlying 3D [canvas] component and [overlayRoot].
     */
    fun resizeCanvas(width: Int, height: Int) {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        canvas.style.width = CssLength.px(safeW)
        canvas.style.height = CssLength.px(safeH)
        syncOverlayBoundsToCanvas()
    }

    override fun attachOverlay(overlay: AbstractOverlay) {
        super.attachOverlay(overlay)
        syncOverlayBoundsToCanvas()
    }
}
