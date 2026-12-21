package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.media.alien.MediaAlienExtension
import com.nexustools.genericui.ext.media.alien.VideoPlayerAlienImpl
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.css.WebResolvedElementStyle
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.genericui.image.ImageBuffer

/**
 * Desktop [WebViewFeaturePlugin] providing HTML5 `<video>`, `<audio>`, `<track>`, and
 * Web Audio (`AudioContext`, `webkitAudioContext`, `OfflineAudioContext`) support backed by
 * `:extensions:media:media:alien` and [WebAudioEngine].
 */
object MediaWebViewFeaturePlugin : WebViewFeaturePlugin {
    override val pluginId: String = "genericui.media"
    override val capabilityKey: String = WebViewCapabilities.FEATURE_MEDIA
    override val defaultEnabled: Boolean = false

    override fun registerAlienExtensions() {
        MediaAlienExtension.register()
    }

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        WebMediaElementController.getOrCreateAudioEngines(context.engine)
        val trackListController = WebMediaTrackListController(context)
        trackListController.install()
        val mediaSourceBridge = NjsMediaSourceBridge(context, trackListController)
        mediaSourceBridge.install()
        WebMediaElementController.registerMediaSourceBridge(context.engine, mediaSourceBridge)
        val mediaAndAudioBridge = NjsMediaAndAudioBridge(context, trackListController, mediaSourceBridge)
        mediaAndAudioBridge.install()
        WebMediaElementController.registerMediaAudioBridge(context.engine, mediaAndAudioBridge)
    }

    override fun createAlienNodeForElement(
        element: WebDomElement,
        engine: WebAlienDocumentEngine,
        resolvedStyle: WebResolvedElementStyle
    ): AlienWidgetNode? {
        val tag = element.lowerTagName
        if ((tag == "video" || tag == "audio") && engine.capabilities.isEnabled(capabilityKey, defaultEnabled)) {
            return WebMediaElementController.createOrUpdateMediaAlienNode(element, engine, resolvedStyle)
        }
        return null
    }

    override fun captureCanvasToImageBuffer(
        canvasElement: WebDomElement,
        engine: WebAlienDocumentEngine
    ): ImageBuffer? {
        if (canvasElement.lowerTagName == "video" && engine.capabilities.isEnabled(capabilityKey, defaultEnabled)) {
            val impl = WebMediaElementController.getAttachedVideoPlayerImpl(canvasElement) ?: return null
            if (impl.delegate.isPlaying()) {
                impl.delegate.stepHeadlessPlaybackIfNeeded(1.0 / 60.0)
            }
            return impl.delegate.copyLatestVideoFrame()
        }
        return null
    }

    override fun hasPendingAsyncWork(runtime: WebViewWorkerRuntime): Boolean =
        WebMediaElementController.hasPendingMediaAudioReadiness(runtime.engine) ||
            WebMediaElementController.hasActiveVideoPlaybackOrFrames(runtime.engine)

    override fun pumpAsyncWork(runtime: WebViewWorkerRuntime) {
        WebMediaElementController.pumpMediaSourceBridges(runtime.engine)
        WebMediaElementController.pumpMediaAudioBridges(runtime.engine)
        WebMediaElementController.pumpVideoFrameUpdates(runtime.engine)
    }

    override fun disposeElementBacking(element: WebDomElement, backingImpl: Any): Boolean {
        if (backingImpl is VideoPlayerAlienImpl) {
            WebMediaElementController.disposeMediaElement(element, backingImpl)
            return true
        }
        return false
    }

    override fun onDocumentDisposed(engine: WebAlienDocumentEngine) {
        WebMediaElementController.disposeAudioEngines(engine)
        WebMediaElementController.disposeMediaSourceBridges(engine)
        WebMediaElementController.disposeMediaAudioBridges(engine)
        WebMediaElementController.clearVideoPlayers(engine)
    }

    override fun onWorkerDisposed(runtime: WebViewWorkerRuntime) {
        WebMediaElementController.unregisterWorkerBridges(runtime.engine)
    }
}
