package com.nexustools.genericui.ext.canvas2d.overlay

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.ext.canvas2d.Canvas2DExtension
import com.nexustools.genericui.ext.overlay.AbstractOverlay
import com.nexustools.genericui.ext.overlay.OverlayHostBox
import com.nexustools.genericui.style.css.CssLength
import kotlin.math.roundToInt

/**
 * Generic overlay host wrapping a [Canvas2D] and extending [OverlayHostBox].
 *
 * Does not attach any default overlay unless an [AbstractOverlay] is explicitly provided via
 * [initialOverlay] or [attachOverlay].
 */
open class Canvas2DOverlayHost(
    val canvas: Canvas2D = Canvas2D(),
    initialOverlay: AbstractOverlay? = null
) : OverlayHostBox(
    content = canvas,
    initialOverlay = null
) {

    init {
        Canvas2DExtension.ensureStyleSheetRegistered()
        htmlTag = "genericui:canvas-2d-overlay-host"
        addClass("canvas-2d-overlay-host")
        overlayRoot.addClass("canvas-2d-overlay-root")
        bindToFramePresentTarget(canvas)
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
     * Resizes both the underlying [canvas] surface and [overlayRoot].
     */
    fun resizeCanvas(width: Int, height: Int) {
        canvas.syncSurfaceSize(width, height)
        syncOverlayBoundsToCanvas()
    }

    override fun attachOverlay(overlay: AbstractOverlay) {
        super.attachOverlay(overlay)
        syncOverlayBoundsToCanvas()
    }
}
