package com.nexustools.genericui.ext.svg.webview

import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.svg.Svg
import com.nexustools.genericui.ext.svg.alien.SvgAlienExtension
import com.nexustools.genericui.ext.svg.alien.SvgAlienImpl
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.css.WebResolvedElementStyle
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.genericui.image.ImageBuffer

/**
 * Companion [WebViewFeaturePlugin] providing inline `<svg>` Alien scene graph rendering and
 * `<img src="*.svg">` / `data:image/svg+xml` raster decoding for desktop WebView workers.
 */
object SvgWebViewFeaturePlugin : WebViewFeaturePlugin {
    override val pluginId: String = "genericui.svg"
    override val capabilityKey: String = WebViewCapabilities.FEATURE_SVG
    override val defaultEnabled: Boolean = true

    override fun registerAlienExtensions() {
        SvgAlienExtension.register()
    }

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        NjsSvgDomBridge(context).install()
    }

    override fun createAlienNodeForElement(
        element: WebDomElement,
        engine: WebAlienDocumentEngine,
        resolvedStyle: WebResolvedElementStyle
    ): AlienWidgetNode? {
        if (!engine.capabilities.isEnabled(capabilityKey, defaultEnabled)) return null
        if (!element.tagName.equals("svg", ignoreCase = true)) return null
        return WebSvgElementController.obtainOrUpdateAlienNode(
            element = element,
            engine = engine,
            resolvedStyle = resolvedStyle
        )
    }

    override fun decodeCustomImageBytes(
        bytes: ByteArray,
        mimeType: String,
        src: String,
        engine: WebAlienDocumentEngine
    ): ImageBuffer? {
        if (!engine.capabilities.isEnabled(capabilityKey, defaultEnabled)) return null
        if (!isSvgImageSource(bytes, mimeType, src)) return null
        val svg = Svg.fromXml(bytes.decodeToString())
        val natural = svg.resolveIntrinsicPixelSize()
        return svg.renderToImageBuffer(
            widthPx = natural.width.coerceAtLeast(1),
            heightPx = natural.height.coerceAtLeast(1)
        )
    }

    override fun disposeElementBacking(element: WebDomElement, backingImpl: Any): Boolean {
        val svgImpl = backingImpl as? SvgAlienImpl ?: return false
        svgImpl.dispose()
        WebSvgElementController.clearAttachments(element)
        return true
    }

    private fun isSvgImageSource(bytes: ByteArray, mimeType: String, src: String): Boolean {
        if (mimeType.contains("svg", ignoreCase = true)) return true
        val cleanSrc = src.substringBefore('?').substringBefore('#').trim()
        if (src.lowercase().endsWith(".svg") || cleanSrc.lowercase().endsWith(".svg")) return true
        return looksLikeSvgBytes(bytes)
    }

    private fun looksLikeSvgBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val previewLen = minOf(bytes.size, 512)
        val header = bytes.decodeToString(0, previewLen).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (header.startsWith("<svg", ignoreCase = true)) return true
        if (header.startsWith("<?xml", ignoreCase = true)) {
            return bytes.decodeToString().contains("<svg", ignoreCase = true)
        }
        return false
    }
}
