package com.nexustools.genericui.ext.canvas3d.webview

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.Canvas3DConfig
import com.nexustools.genericui.component.media.GLContextAttributes
import com.nexustools.genericui.component.media.GLContextVersion
import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.canvas3d.alien.AlienOffscreenGlContext
import com.nexustools.genericui.ext.canvas3d.alien.Canvas3DAlienExtension
import com.nexustools.genericui.ext.canvas3d.alien.Canvas3DAlienImpl
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.PixelFormat

/**
 * Manages [Canvas3DAlienImpl] / [AlienOffscreenGlContext] lifecycle (creation, resize,
 * framebuffer readback capture, and disposal) for HTML `<canvas>` WebGL elements inside
 * [WebAlienDocumentEngine].
 */
object WebCanvas3DContextController {

    fun ensureWebGLContext(
        engine: WebAlienDocumentEngine,
        canvasElement: WebDomElement,
        version: Int,
        alpha: Boolean,
        depth: Boolean,
        stencil: Boolean
    ): AlienOffscreenGlContext? {
        if (!engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_WEBGL, false)) return null
        Canvas3DAlienExtension.register()

        val existing = engine.getPluginAlienImpl(canvasElement)
        if (existing is Canvas3DAlienImpl) {
            return existing.getRenderingContext() as? AlienOffscreenGlContext
        }
        if (existing != null) {
            // Canvas already owns a non-3D backing context (e.g. 2D).
            return null
        }

        val w = (canvasElement.getAttribute("width")?.toIntOrNull() ?: 300).coerceAtLeast(1)
        val h = (canvasElement.getAttribute("height")?.toIntOrNull() ?: 150).coerceAtLeast(1)
        val glAttrs = GLContextAttributes(
            version = if (version >= 2) GLContextVersion.ES_3_0 else GLContextVersion.ES_3_0,
            alpha = alpha,
            depth = depth,
            stencil = stencil
        )
        val comp = Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
            config = Canvas3DConfig(gl = glAttrs),
            width = w,
            height = h
        )
        val impl = (AlienExtension.createExtensionNativeImpl(comp, engine.session, engine.hostFactory) as? Canvas3DAlienImpl)
            ?: Canvas3DAlienImpl(component = comp, session = engine.session)
        impl.node.preferredSize = Size(w, h)
        engine.attachPluginAlienImpl(canvasElement, impl)
        canvasElement.setPluginAttachment(Canvas3DWebViewFeaturePlugin.pluginId, comp)
        engine.bindAlienNodeToElement(canvasElement, impl.node)
        engine.markDomTreeDirty()

        val glCtx = impl.getRenderingContext() as? AlienOffscreenGlContext
        if (glCtx == null) {
            engine.emitDiagnostic("warn", "Canvas3DAlienImpl did not yield an AlienOffscreenGlContext")
        }
        return glCtx
    }

    fun resizeCanvasBackingIfNeeded(
        canvasElement: WebDomElement,
        width: Int,
        height: Int,
        engine: WebAlienDocumentEngine
    ): AlienWidgetNode? {
        val impl3d = engine.getPluginAlienImpl(canvasElement) as? Canvas3DAlienImpl ?: return null
        val targetW = width.coerceAtLeast(1)
        val targetH = height.coerceAtLeast(1)
        if (impl3d.getSurfaceWidth() != targetW || impl3d.getSurfaceHeight() != targetH) {
            impl3d.resizeSurface(targetW, targetH)
        }
        impl3d.node.preferredSize = Size(targetW, targetH)
        return impl3d.node
    }

    fun captureCanvasToImageBuffer(
        canvasElement: WebDomElement,
        engine: WebAlienDocumentEngine
    ): ImageBuffer? {
        val impl3d = engine.getPluginAlienImpl(canvasElement) as? Canvas3DAlienImpl ?: return null
        impl3d.present()
        val rgba = impl3d.captureFrameToRgba()
        val w = impl3d.getSurfaceWidth()
        val h = impl3d.getSurfaceHeight()
        return ImageBuffer(w, h, PixelFormat.RGBA_8888, ImageColorSpace.SRGB, rgba)
    }

    fun disposeElementBacking(
        element: WebDomElement,
        backingImpl: Any
    ): Boolean {
        if (backingImpl !is Canvas3DAlienImpl) return false
        backingImpl.dispose()
        element.removePluginAttachment(Canvas3DWebViewFeaturePlugin.pluginId)
        return true
    }
}
