package com.nexustools.genericui.ext.webview.desktop.plugin

import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.webview.desktop.css.WebResolvedElementStyle
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.BaseObject

/**
 * Modular feature plugin SPI for `:extensions:ui:webview` desktop runtimes.
 *
 * Companion `:webview` modules (for example SVG, Canvas3D/WebGL, media/WebAudio, WebSockets,
 * notifications, gamepad, text-to-speech, or service workers) register a [WebViewFeaturePlugin]
 * implementation via [WebViewFeaturePluginRegistry] to install worker-side JavaScript APIs,
 * integrate Alien node rendering/canvas/image decoding hooks, and handle host-side privileged
 * operations over IPC.
 */
interface WebViewFeaturePlugin {
    val pluginId: String

    val capabilityKey: String
        get() = ""

    val defaultEnabled: Boolean
        get() = false

    fun registerAlienExtensions() {}

    fun installWorkerApis(context: WebViewWorkerPluginContext) {}

    fun createAlienNodeForElement(
        element: WebDomElement,
        engine: WebAlienDocumentEngine,
        resolvedStyle: WebResolvedElementStyle
    ): AlienWidgetNode? = null

    fun createCanvasContext(
        canvasElement: WebDomElement,
        contextId: String,
        attrs: BaseObject?,
        context: WebViewWorkerPluginContext
    ): BaseObject? = null

    fun resizeCanvasBackingIfNeeded(
        canvasElement: WebDomElement,
        width: Int,
        height: Int,
        engine: WebAlienDocumentEngine
    ): AlienWidgetNode? = null

    fun captureCanvasToImageBuffer(
        canvasElement: WebDomElement,
        engine: WebAlienDocumentEngine
    ): ImageBuffer? = null

    fun decodeCustomImageBytes(
        bytes: ByteArray,
        mimeType: String,
        src: String,
        engine: WebAlienDocumentEngine
    ): ImageBuffer? = null

    fun hasPendingAsyncWork(runtime: WebViewWorkerRuntime): Boolean = false

    fun pumpAsyncWork(runtime: WebViewWorkerRuntime) {}

    fun disposeElementBacking(element: WebDomElement, backingImpl: Any): Boolean = false

    fun onDocumentDisposed(engine: WebAlienDocumentEngine) {}

    fun onWorkerDisposed(runtime: WebViewWorkerRuntime) {}

    fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = null

    suspend fun handleHostPluginRequestSuspend(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = handleHostPluginRequest(requestId, payload, context)

    fun onHostSessionAttached(context: WebViewHostPluginContext) {}

    fun onHostSessionDetached(context: WebViewHostPluginContext) {}
}
