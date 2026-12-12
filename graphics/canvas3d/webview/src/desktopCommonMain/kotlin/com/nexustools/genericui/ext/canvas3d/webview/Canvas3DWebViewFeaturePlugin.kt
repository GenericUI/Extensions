@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.canvas3d.webview

import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.canvas3d.alien.Canvas3DAlienExtension
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Null
import kotlin.concurrent.atomics.AtomicInt

/**
 * [WebViewFeaturePlugin] providing desktop WebGL 1 & WebGL 2 `<canvas>` contexts backed by
 * `:extensions:graphics:canvas3d:alien` (`Canvas3DAlienImpl` / `AlienOffscreenGlContext`).
 */
object Canvas3DWebViewFeaturePlugin : WebViewFeaturePlugin {
    override val pluginId: String = "genericui.canvas3d"
    override val capabilityKey: String = WebViewCapabilities.FEATURE_WEBGL
    override val defaultEnabled: Boolean = false

    private val lock = AtomicInt(0)
    private val bridgesByContext = LinkedHashMap<WebViewWorkerPluginContext, NjsWebGlBridge>()

    private inline fun <T> withLock(block: () -> T): T {
        while (!lock.compareAndSet(0, 1)) {
            // Brief spin protecting per-worker bridge registry.
        }
        return try {
            block()
        } finally {
            lock.store(0)
        }
    }

    private fun getOrCreateBridge(context: WebViewWorkerPluginContext): NjsWebGlBridge {
        return withLock {
            bridgesByContext.getOrPut(context) {
                NjsWebGlBridge(context).also { it.installConstructors() }
            }
        }
    }

    override fun registerAlienExtensions() {
        Canvas3DAlienExtension.register()
    }

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return
        getOrCreateBridge(context)
    }

    override fun createCanvasContext(
        canvasElement: WebDomElement,
        contextId: String,
        attrs: BaseObject?,
        context: WebViewWorkerPluginContext
    ): BaseObject? {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return null
        val normalized = contextId.lowercase()
        if (normalized != "webgl" &&
            normalized != "experimental-webgl" &&
            normalized != "webgl2" &&
            normalized != "experimental-webgl2"
        ) {
            return null
        }
        val bridge = getOrCreateBridge(context)
        val created = bridge.getOrCreateWebGlContext(canvasElement, normalized, attrs)
        return created.takeIf { it !== Null }
    }

    override fun resizeCanvasBackingIfNeeded(
        canvasElement: WebDomElement,
        width: Int,
        height: Int,
        engine: WebAlienDocumentEngine
    ): AlienWidgetNode? =
        WebCanvas3DContextController.resizeCanvasBackingIfNeeded(canvasElement, width, height, engine)

    override fun captureCanvasToImageBuffer(
        canvasElement: WebDomElement,
        engine: WebAlienDocumentEngine
    ): ImageBuffer? =
        WebCanvas3DContextController.captureCanvasToImageBuffer(canvasElement, engine)

    override fun disposeElementBacking(
        element: WebDomElement,
        backingImpl: Any
    ): Boolean {
        val disposed = WebCanvas3DContextController.disposeElementBacking(element, backingImpl)
        if (disposed) {
            val activeBridges = withLock { bridgesByContext.values.toList() }
            for (bridge in activeBridges) {
                bridge.disposeElementContext(element)
            }
        }
        return disposed
    }
}
