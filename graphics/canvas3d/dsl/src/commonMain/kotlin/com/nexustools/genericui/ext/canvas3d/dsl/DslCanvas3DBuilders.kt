package com.nexustools.genericui.ext.canvas3d.dsl

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.Canvas3DConfig
import com.nexustools.genericui.component.media.GpuRenderContext
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.ext.canvas3d.ScrollCanvas3D
import com.nexustools.genericui.ext.canvas3d.ScrollCanvas3DListener
import com.nexustools.genericui.ext.dsl.GenericUiDslMarker
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendType

/**
 * In-place [Canvas3D] builder for OpenGL ES or Vulkan 3D rendering.
 */
fun AbstractContainer.canvas3D(
    backend: GpuBackendType = GpuBackendType.VULKAN,
    acceleration: GpuAccelerationPolicy = GpuAccelerationPolicy.HARDWARE_PREFERRED,
    config: Canvas3DConfig = Canvas3DConfig(),
    width: Int = 800,
    height: Int = 600,
    id: String? = null,
    classes: String? = null,
    onRender: ((GpuRenderContext, Double, Double, Long) -> Unit)? = null,
    block: (@GenericUiDslMarker Canvas3D.() -> Unit)? = null
): Canvas3D {
    val canvas = Canvas3D(
        backend = backend,
        acceleration = acceleration,
        config = config,
        width = width,
        height = height
    )
    if (!classes.isNullOrBlank()) {
        canvas.addClass(classes)
    }
    if (!id.isNullOrBlank()) {
        canvas.id = id
    }
    if (onRender != null) {
        canvas.registerVBlankRender { ctx, deltaMs, elapsedMs, frameIdx ->
            onRender(ctx, deltaMs, elapsedMs, frameIdx)
        }
    }
    if (block != null) {
        canvas.block()
    }
    addChild(canvas)
    return canvas
}

/**
 * In-place [ScrollCanvas3D] builder with configurable viewport and virtual content dimensions
 * and optional [onScroll] and [onRender] listeners.
 */
fun AbstractContainer.scrollCanvas3D(
    viewportWidth: Int = 800,
    viewportHeight: Int = 600,
    contentWidth: Int = viewportWidth,
    contentHeight: Int = viewportHeight,
    backend: GpuBackendType = GpuBackendType.VULKAN,
    acceleration: GpuAccelerationPolicy = GpuAccelerationPolicy.HARDWARE_PREFERRED,
    config: Canvas3DConfig = Canvas3DConfig(),
    id: String? = null,
    classes: String? = null,
    onScroll: ScrollCanvas3DListener? = null,
    onRender: ((GpuRenderContext, Double, Double, Long) -> Unit)? = null,
    block: (@GenericUiDslMarker ScrollCanvas3D.() -> Unit)? = null
): ScrollCanvas3D {
    val scrollCanvas = ScrollCanvas3D(
        viewportWidth = viewportWidth,
        viewportHeight = viewportHeight,
        contentWidth = contentWidth,
        contentHeight = contentHeight,
        backend = backend,
        acceleration = acceleration,
        config = config
    )
    if (!classes.isNullOrBlank()) {
        scrollCanvas.addClass(classes)
    }
    if (!id.isNullOrBlank()) {
        scrollCanvas.id = id
    }
    if (onScroll != null) {
        scrollCanvas.onScroll(onScroll)
    }
    if (onRender != null) {
        scrollCanvas.registerVBlankRender { ctx, deltaMs, elapsedMs, frameIdx ->
            onRender(ctx, deltaMs, elapsedMs, frameIdx)
        }
    }
    if (block != null) {
        scrollCanvas.block()
    }
    addChild(scrollCanvas)
    return scrollCanvas
}
