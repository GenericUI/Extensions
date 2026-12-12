package com.nexustools.genericui.ext.webview.desktop.plugin

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.canvas2d.alien.Canvas2DAlienExtension
import com.nexustools.genericui.ext.canvas2d.alien.Canvas2DAlienImpl
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer

/**
 * Built-in [WebViewFeaturePlugin] managing `canvas2d` Alien extension registration and
 * HTML `<canvas>` `2d` rendering-context lifecycle inside [WebAlienDocumentEngine].
 */
object Canvas2DWebViewFeaturePlugin : WebViewFeaturePlugin {
    const val PLUGIN_ID: String = "genericui.canvas2d"

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = WebViewCapabilities.FEATURE_CANVAS2D
    override val defaultEnabled: Boolean = true

    override fun registerAlienExtensions() {
        Canvas2DAlienExtension.register()
    }

    internal fun ensureCanvas2DContext(
        canvasElement: WebDomElement,
        engine: WebAlienDocumentEngine
    ): ImageBuffer2DContext? {
        if (!engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_CANVAS2D, true)) return null
        val w = (canvasElement.getAttribute("width")?.toIntOrNull() ?: 300).coerceAtLeast(1)
        val h = (canvasElement.getAttribute("height")?.toIntOrNull() ?: 150).coerceAtLeast(1)
        val existing = engine.getPluginAlienImpl(canvasElement) as? Canvas2DAlienImpl
        if (existing != null) {
            canvasElement.activeContextKind = "2d"
            return existing.getRenderingContext()
        }
        val activeKind = canvasElement.activeContextKind
        if (activeKind != null && activeKind != "2d") return null
        val comp = Canvas2D(width = w, height = h, doubleBuffer = true, initialAntialias = true)
        val impl = (AlienExtension.createExtensionNativeImpl(comp, engine.session, engine.hostFactory) as? Canvas2DAlienImpl)
            ?: Canvas2DAlienImpl(canvasComponent = comp, doubleBuffer = true, session = engine.session)
        impl.node.preferredSize = Size(w, h)
        canvasElement.backingCanvas2D = comp
        canvasElement.activeContextKind = "2d"
        engine.attachPluginAlienImpl(canvasElement, impl)
        return impl.getRenderingContext()
    }

    override fun resizeCanvasBackingIfNeeded(
        canvasElement: WebDomElement,
        width: Int,
        height: Int,
        engine: WebAlienDocumentEngine
    ): AlienWidgetNode? {
        if (!engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_CANVAS2D, true)) return null
        if (canvasElement.backingCanvas2D == null) return null
        val impl2d = engine.getPluginAlienImpl(canvasElement) as? Canvas2DAlienImpl ?: return null
        if (impl2d.getSurfaceWidth() != width || impl2d.getSurfaceHeight() != height) {
            impl2d.getRenderingContext().resizeSurface(width, height)
        }
        impl2d.node.preferredSize = Size(width, height)
        return impl2d.node
    }

    override fun captureCanvasToImageBuffer(
        canvasElement: WebDomElement,
        engine: WebAlienDocumentEngine
    ): ImageBuffer? {
        val impl2d = engine.getPluginAlienImpl(canvasElement) as? Canvas2DAlienImpl ?: return null
        return impl2d.getRenderingContext().toImageBuffer()
    }

    override fun disposeElementBacking(element: WebDomElement, backingImpl: Any): Boolean {
        if (backingImpl is Canvas2DAlienImpl) {
            backingImpl.dispose()
            return true
        }
        return false
    }
}
