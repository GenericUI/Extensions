package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.component.media.SubtitleCue
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.component.media.WebVttSrtParser
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.media.alien.MediaAlienExtension
import com.nexustools.genericui.ext.media.alien.VideoPlayerAlienImpl
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.css.WebResolvedElementStyle
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CancellationException

/**
 * Coordinates `<video>`, `<audio>`, and `<track>` backing [VideoPlayerAlienImpl] lifecycles,
 * source/subtitle loading, MIME capability checks, and per-document [WebAudioEngine] tracking
 * using [WebDomElement] plugin attachments without storing media fields on core DOM classes.
 */
object WebMediaElementController {
    private const val KEY_VIDEO_PLAYER_IMPL = "genericui.media.videoPlayerImpl"
    private const val KEY_LOADED_MEDIA_SRC = "genericui.media.loadedSrcKey"
    private const val KEY_LOADED_MEDIA_URL = "genericui.media.loadedResolvedUrl"
    private const val KEY_LOADED_DECODED_AUDIO = "genericui.media.loadedDecodedAudio"
    private const val KEY_TEXT_TRACKS = "genericui.media.textTracks"
    private const val KEY_POSTER_URL = "genericui.media.posterUrl"
    private const val KEY_POSTER_IMAGE = "genericui.media.posterImage"
    internal const val KEY_PLAY_REQUESTED = "genericui.media.playRequested"

    private val lock = KNodePlatformLock()
    private val audioEnginesByEngine = LinkedHashMap<WebAlienDocumentEngine, MutableList<WebAudioEngine>>()
    private val mediaSourceBridgesByEngine = LinkedHashMap<WebAlienDocumentEngine, MutableList<NjsMediaSourceBridge>>()
    private val mediaAudioBridgesByEngine = LinkedHashMap<WebAlienDocumentEngine, MutableList<NjsMediaAndAudioBridge>>()
    private val videoPlayersByEngine = LinkedHashMap<WebAlienDocumentEngine, MutableList<VideoPlayerAlienImpl>>()

    private inline fun <T> withLock(block: () -> T): T = lock.withLock(block)

    fun getOrCreateAudioEngines(engine: WebAlienDocumentEngine): MutableList<WebAudioEngine> =
        withLock {
            audioEnginesByEngine.getOrPut(engine) { ArrayList() }
        }

    fun registerAudioEngine(engine: WebAlienDocumentEngine, audioEngine: WebAudioEngine) {
        withLock {
            audioEnginesByEngine.getOrPut(engine) { ArrayList() }.add(audioEngine)
        }
    }

    fun registerMediaSourceBridge(engine: WebAlienDocumentEngine, bridge: NjsMediaSourceBridge) {
        withLock {
            val list = mediaSourceBridgesByEngine.getOrPut(engine) { ArrayList() }
            if (bridge !in list) list.add(bridge)
        }
    }

    fun pumpMediaSourceBridges(engine: WebAlienDocumentEngine) {
        val snapshot = withLock {
            mediaSourceBridgesByEngine[engine]?.toList().orEmpty()
        }
        for (bridge in snapshot) {
            bridge.pumpPendingRefeeds()
        }
    }

    fun disposeMediaSourceBridges(engine: WebAlienDocumentEngine) {
        val snapshot = withLock {
            mediaSourceBridgesByEngine[engine]?.toList().orEmpty()
        }
        for (bridge in snapshot) {
            bridge.disposeAll()
        }
    }

    fun registerMediaAudioBridge(engine: WebAlienDocumentEngine, bridge: NjsMediaAndAudioBridge) {
        withLock {
            val list = mediaAudioBridgesByEngine.getOrPut(engine) { ArrayList() }
            if (bridge !in list) list.add(bridge)
        }
    }

    fun pumpMediaAudioBridges(engine: WebAlienDocumentEngine) {
        val snapshot = withLock {
            mediaAudioBridgesByEngine[engine]?.toList().orEmpty()
        }
        for (bridge in snapshot) {
            bridge.pumpAsyncMediaReadiness()
        }
    }

    fun disposeMediaAudioBridges(engine: WebAlienDocumentEngine) {
        val snapshot = withLock {
            mediaAudioBridgesByEngine[engine]?.toList().orEmpty()
        }
        for (bridge in snapshot) {
            bridge.clearDocumentState()
        }
    }

    fun unregisterWorkerBridges(engine: WebAlienDocumentEngine) {
        val (sourceBridges, audioBridges, audioEngines) = withLock {
            videoPlayersByEngine.remove(engine)
            Triple(
                mediaSourceBridgesByEngine.remove(engine)?.toList().orEmpty(),
                mediaAudioBridgesByEngine.remove(engine)?.toList().orEmpty(),
                audioEnginesByEngine.remove(engine)?.toList().orEmpty()
            )
        }
        for (bridge in sourceBridges) {
            bridge.disposeAll()
        }
        for (bridge in audioBridges) {
            bridge.clearDocumentState()
        }
        for (audioEngine in audioEngines) {
            audioEngine.state = "closed"
            audioEngine.disposeAll()
        }
    }

    fun hasPendingMediaAudioReadiness(engine: WebAlienDocumentEngine): Boolean {
        val snapshot = withLock { mediaAudioBridgesByEngine[engine]?.toList().orEmpty() }
        return snapshot.any { it.hasPendingAsyncReadiness() }
    }

    fun disposeAudioEngines(engine: WebAlienDocumentEngine) {
        val snapshot = withLock {
            audioEnginesByEngine.remove(engine)?.toList().orEmpty()
        }
        for (audioEngine in snapshot) {
            audioEngine.state = "closed"
            audioEngine.disposeAll()
        }
    }

    fun getAttachedVideoPlayerImpl(mediaEl: WebDomElement): VideoPlayerAlienImpl? =
        withLock { mediaEl.getPluginAttachment(KEY_VIDEO_PLAYER_IMPL) as? VideoPlayerAlienImpl }

    @Suppress("UNCHECKED_CAST")
    fun getParsedTextTracks(mediaEl: WebDomElement): List<Pair<String, List<SubtitleCue>>> =
        withLock { (mediaEl.getPluginAttachment(KEY_TEXT_TRACKS) as? List<Pair<String, List<SubtitleCue>>>).orEmpty() }

    fun computeMediaSourceKey(mediaEl: WebDomElement): String {
        val childSources = mediaEl.children
            .filter { it.lowerTagName == "source" }
            .joinToString(",") { it.getAttribute("src").orEmpty() }
        return mediaEl.getAttribute("src").orEmpty() + "|" + childSources
    }

    fun ensureVideoPlayerImpl(
        mediaEl: WebDomElement,
        engine: WebAlienDocumentEngine
    ): VideoPlayerAlienImpl {
        val existing = (engine.getPluginAlienImpl(mediaEl) as? VideoPlayerAlienImpl)
            ?: getAttachedVideoPlayerImpl(mediaEl)
        if (existing != null && !existing.isDisposed) {
            withLock {
                val list = videoPlayersByEngine.getOrPut(engine) { ArrayList() }
                if (existing !in list) list.add(existing)
            }
            mediaEl.setPluginAttachment(KEY_VIDEO_PLAYER_IMPL, existing)
            syncVideoPoster(mediaEl, engine, existing)
            return existing
        }
        MediaAlienExtension.register()
        val player = VideoPlayer()
        val impl = (AlienExtension.createExtensionNativeImpl(player, engine.session, engine.hostFactory) as? VideoPlayerAlienImpl)
            ?: VideoPlayerAlienImpl(videoPlayerComponent = player, session = engine.session)
        impl.enableOffscreenFrameCapture(true)
        impl.setMuted(mediaEl.hasAttribute("muted"))
        impl.setLoop(mediaEl.hasAttribute("loop"))
        val node = engine.attachPluginAlienImpl(mediaEl, impl)
        engine.bindAlienNodeToElement(mediaEl, node)
        withLock {
            val list = videoPlayersByEngine.getOrPut(engine) { ArrayList() }
            if (impl !in list) list.add(impl)
        }
        mediaEl.setPluginAttachment(KEY_VIDEO_PLAYER_IMPL, impl)
        syncVideoPoster(mediaEl, engine, impl)
        engine.markDomTreeDirty()
        return impl
    }

    fun createOrUpdateMediaAlienNode(
        element: WebDomElement,
        engine: WebAlienDocumentEngine,
        resolvedStyle: WebResolvedElementStyle? = null
    ): AlienWidgetNode {
        val impl = ensureVideoPlayerImpl(element, engine)
        syncVideoPoster(element, engine, impl)
        syncVideoObjectFit(element, engine, impl, resolvedStyle)
        val key = computeMediaSourceKey(element)
        val prevKey = element.getPluginAttachment(KEY_LOADED_MEDIA_SRC) as? String
        if (prevKey != key && key.isNotEmpty() && key != "|") {
            element.setPluginAttachment(KEY_LOADED_MEDIA_SRC, key)
            loadMediaElementSource(element, engine)
        }
        if (element.lowerTagName == "audio" && !element.hasAttribute("controls")) {
            impl.node.preferredSize = Size(0, 0)
        } else {
            val wAttr = element.getAttribute("width")?.toIntOrNull()
            val hAttr = element.getAttribute("height")?.toIntOrNull()
            if (wAttr != null || hAttr != null) {
                impl.node.preferredSize = Size(wAttr ?: 300, hAttr ?: 150)
            }
        }
        return impl.node
    }

    fun syncVideoObjectFit(
        element: WebDomElement,
        engine: WebAlienDocumentEngine,
        impl: VideoPlayerAlienImpl,
        resolvedStyle: WebResolvedElementStyle? = null
    ) {
        if (element.lowerTagName != "video") return
        val style = resolvedStyle ?: engine.cssResolver.resolveElementStyle(
            element,
            engine.session.viewportWidth,
            engine.session.viewportHeight
        )
        val targetMode = when (style.mergedStyle.objectFit) {
            ObjectFit.CONTAIN, ObjectFit.SCALE_DOWN, ObjectFit.NONE -> VideoResizeMode.FIT
            ObjectFit.COVER -> VideoResizeMode.FILL
            ObjectFit.FILL -> VideoResizeMode.STRETCH
            null -> {
                val rawFit = (style.resolvedExtraProperties["object-fit"] ?: element.getAttribute("object-fit"))
                    ?.trim()
                    ?.lowercase()
                when (rawFit) {
                    "cover" -> VideoResizeMode.FILL
                    "fill" -> VideoResizeMode.STRETCH
                    "contain", "scale-down", "none" -> VideoResizeMode.FIT
                    else -> VideoResizeMode.FIT
                }
            }
        }
        if (impl.getResizeMode() != targetMode) {
            impl.setResizeMode(targetMode)
        }
    }

    fun syncVideoPoster(
        mediaEl: WebDomElement,
        engine: WebAlienDocumentEngine,
        impl: VideoPlayerAlienImpl
    ) {
        if (mediaEl.lowerTagName != "video") return
        val rawPoster = mediaEl.getAttribute("poster")?.trim()?.takeIf { it.isNotEmpty() }
        if (rawPoster == null) {
            mediaEl.removePluginAttachment(KEY_POSTER_URL)
            mediaEl.removePluginAttachment(KEY_POSTER_IMAGE)
            impl.posterImage = null
            return
        }
        val mediaBaseUrl = engine.resolveDocumentBaseUrl(mediaEl.ownerDocument?.url ?: engine.document.url)
        val resolvedPosterUrl = engine.resourceLoader.resolveUrl(rawPoster, mediaBaseUrl)
        val cachedPosterUrl = mediaEl.getPluginAttachment(KEY_POSTER_URL) as? String
        if (cachedPosterUrl == resolvedPosterUrl) {
            val cachedImg = mediaEl.getPluginAttachment(KEY_POSTER_IMAGE) as? ImageBuffer
            if (impl.posterImage !== cachedImg) {
                impl.posterImage = cachedImg
            }
            return
        }
        mediaEl.setPluginAttachment(KEY_POSTER_URL, resolvedPosterUrl)
        try {
            val res = engine.resourceLoader.loadSubresourceSync(rawPoster, mediaBaseUrl, timeoutMs = 4_000L)
            if (!res.ok || res.bytes.isEmpty()) {
                mediaEl.removePluginAttachment(KEY_POSTER_IMAGE)
                impl.posterImage = null
                engine.emitDiagnostic(
                    "warn",
                    "Failed loading <video> poster '$rawPoster': ${res.status} ${res.statusText}"
                )
                return
            }
            val bytes = res.bytes
            val customBuffer = WebViewFeaturePluginRegistry.all().firstNotNullOfOrNull {
                it.decodeCustomImageBytes(bytes, res.mimeType, resolvedPosterUrl, engine)
            }
            if (customBuffer == null && !engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_SVG, true)) {
                val lowerPath = resolvedPosterUrl.substringBefore('?').substringBefore('#').trim().lowercase()
                val isSvg = res.mimeType.contains("svg", ignoreCase = true) ||
                    lowerPath.endsWith(".svg") ||
                    ImageFormat.detectFromHeader(bytes) == ImageFormat.SVG
                if (isSvg) {
                    throw IllegalStateException("SVG poster decoding is disabled (capabilities.svg = false)")
                }
            }
            val decoded = customBuffer ?: run {
                if (ImageFormat.detectFromHeader(bytes) == ImageFormat.UNKNOWN) {
                    throw IllegalArgumentException("Unsupported or corrupt poster image data for '$resolvedPosterUrl'")
                }
                ImageLoader.loadFromBytes(bytes)
            }
            mediaEl.setPluginAttachment(KEY_POSTER_IMAGE, decoded)
            impl.posterImage = decoded
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            mediaEl.removePluginAttachment(KEY_POSTER_IMAGE)
            impl.posterImage = null
            engine.emitDiagnostic(
                "warn",
                "Failed decoding <video> poster '$rawPoster': ${t.message ?: t::class.simpleName}"
            )
        }
    }

    private fun isAudioWavOrPcmPath(lowerPath: String): Boolean =
        lowerPath.endsWith(".wav") || lowerPath.endsWith(".wave") || lowerPath.endsWith(".pcm")

    fun loadMediaElementSource(
        mediaEl: WebDomElement,
        engine: WebAlienDocumentEngine,
        forceReload: Boolean = true
    ): Pair<String?, WebWavDecoder.DecodedAudio?> {
        if (!engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_MEDIA, false)) return null to null
        val key = computeMediaSourceKey(mediaEl)
        if (!forceReload) {
            val prevKey = mediaEl.getPluginAttachment(KEY_LOADED_MEDIA_SRC) as? String
            val prevUrl = mediaEl.getPluginAttachment(KEY_LOADED_MEDIA_URL) as? String
            if (prevKey == key && !prevUrl.isNullOrEmpty()) {
                return prevUrl to (mediaEl.getPluginAttachment(KEY_LOADED_DECODED_AUDIO) as? WebWavDecoder.DecodedAudio)
            }
        }
        val vImpl = ensureVideoPlayerImpl(mediaEl, engine)
        mediaEl.setPluginAttachment(KEY_LOADED_MEDIA_SRC, key)

        val explicitSrc = mediaEl.getAttribute("src")?.trim()?.takeIf { it.isNotEmpty() }
        val candidates = ArrayList<String>()
        if (explicitSrc != null) candidates.add(explicitSrc)
        for (c in mediaEl.children) {
            if (c.lowerTagName == "source") {
                val s = c.getAttribute("src")?.trim()?.takeIf { it.isNotEmpty() }
                val mime = c.getAttribute("type")?.trim()?.lowercase().orEmpty()
                if (s != null && (mime.isEmpty() || canPlayMimeType(mime).isNotEmpty())) {
                    candidates.add(s)
                }
            }
        }

        var chosenResolvedUrl: String? = null
        var decodedAudio: WebWavDecoder.DecodedAudio? = null
        val mediaBaseUrl = engine.resolveDocumentBaseUrl(mediaEl.ownerDocument?.url ?: engine.document.url)
        for (candidate in candidates) {
            if (candidate.startsWith("blob:mediasource/", ignoreCase = true)) {
                chosenResolvedUrl = candidate
                break
            }
            val localFile = engine.resourceLoader.resolveLocalFilePathIfAccessible(candidate, mediaBaseUrl)
            if (localFile != null) {
                chosenResolvedUrl = localFile
                val lowerLocal = localFile.lowercase()
                if (mediaEl.lowerTagName == "audio" || isAudioWavOrPcmPath(lowerLocal)) {
                    val res = engine.resourceLoader.loadSubresourceSync(candidate, mediaBaseUrl, timeoutMs = 4_000L)
                    if (res.ok && res.bytes.isNotEmpty()) {
                        decodedAudio = WebWavDecoder.decodeOrNull(res.bytes)
                    }
                }
                vImpl.setSource(localFile)
                break
            } else {
                val resolvedUrl = engine.resourceLoader.resolveUrl(candidate, mediaBaseUrl)
                val lowerUrl = resolvedUrl.substringBefore('?').substringBefore('#').lowercase()
                val shouldFetchSyncForWavDecode = resolvedUrl.startsWith("data:", ignoreCase = true) ||
                    (mediaEl.lowerTagName == "audio" && isAudioWavOrPcmPath(lowerUrl))
                if (shouldFetchSyncForWavDecode) {
                    val res = engine.resourceLoader.loadSubresourceSync(candidate, mediaBaseUrl, timeoutMs = 5_000L)
                    if (res.ok && res.bytes.isNotEmpty()) {
                        chosenResolvedUrl = res.url
                        decodedAudio = WebWavDecoder.decodeOrNull(res.bytes)
                        vImpl.setSource(res.url)
                        break
                    }
                } else {
                    chosenResolvedUrl = resolvedUrl
                    vImpl.setSource(resolvedUrl)
                    break
                }
            }
        }

        val trackList = ArrayList<Pair<String, List<SubtitleCue>>>()
        for (c in mediaEl.children) {
            if (c.lowerTagName == "track") {
                val trackSrc = c.getAttribute("src")?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                val label = c.getAttribute("label")?.takeIf { it.isNotBlank() } ?: "Subtitles"
                val lang = c.getAttribute("srclang")?.takeIf { it.isNotBlank() } ?: "en"
                val resolvedTrack = engine.resourceLoader.resolveLocalFilePathIfAccessible(trackSrc, mediaBaseUrl)
                    ?: engine.resourceLoader.resolveUrl(trackSrc, mediaBaseUrl)
                vImpl.addExternalSubtitleTrack(label, lang, resolvedTrack)
                val res = engine.resourceLoader.loadSubresourceSync(trackSrc, mediaBaseUrl, timeoutMs = 4_000L)
                if (res.ok) {
                    val parsedCues = WebVttSrtParser.parse(res.decodeUtf8Text())
                    trackList.add(label to parsedCues)
                } else {
                    engine.emitDiagnostic(
                        "warn",
                        "Failed loading <track> '$trackSrc': ${res.status} ${res.statusText}"
                    )
                }
            }
        }
        mediaEl.setPluginAttachment(KEY_TEXT_TRACKS, trackList)
        if (chosenResolvedUrl != null) {
            mediaEl.setPluginAttachment(KEY_LOADED_MEDIA_URL, chosenResolvedUrl)
        } else {
            mediaEl.removePluginAttachment(KEY_LOADED_MEDIA_URL)
        }
        if (decodedAudio != null) {
            mediaEl.setPluginAttachment(KEY_LOADED_DECODED_AUDIO, decodedAudio)
        } else {
            mediaEl.removePluginAttachment(KEY_LOADED_DECODED_AUDIO)
        }
        return chosenResolvedUrl to decodedAudio
    }

    fun canPlayMimeType(rawMime: String): String =
        WebMediaCodecCapabilities.canPlayType(rawMime)

    fun pumpVideoFrameUpdates(engine: WebAlienDocumentEngine): Boolean {
        val snapshot = withLock {
            val list = videoPlayersByEngine[engine] ?: return false
            list.removeAll { it.isDisposed }
            list.toList()
        }
        var anyDirty = false
        for (impl in snapshot) {
            if (impl.syncOffscreenFrameIfNeeded()) {
                anyDirty = true
            }
        }
        return anyDirty
    }

    fun hasActiveVideoPlaybackOrFrames(engine: WebAlienDocumentEngine): Boolean {
        val snapshot = withLock {
            val list = videoPlayersByEngine[engine] ?: return false
            list.removeAll { it.isDisposed }
            list.toList()
        }
        return snapshot.any { it.isPlaying() || it.hasUnpaintedVideoFrame() }
    }

    fun clearVideoPlayers(engine: WebAlienDocumentEngine) {
        withLock {
            videoPlayersByEngine.remove(engine)
        }
    }

    fun disposeMediaElement(mediaEl: WebDomElement, impl: VideoPlayerAlienImpl) {
        impl.dispose()
        withLock {
            for (list in videoPlayersByEngine.values) {
                list.remove(impl)
            }
            mediaEl.removePluginAttachment(KEY_VIDEO_PLAYER_IMPL)
            mediaEl.removePluginAttachment(KEY_LOADED_MEDIA_SRC)
            mediaEl.removePluginAttachment(KEY_LOADED_MEDIA_URL)
            mediaEl.removePluginAttachment(KEY_LOADED_DECODED_AUDIO)
            mediaEl.removePluginAttachment(KEY_TEXT_TRACKS)
            mediaEl.removePluginAttachment(KEY_POSTER_URL)
            mediaEl.removePluginAttachment(KEY_POSTER_IMAGE)
            mediaEl.removePluginAttachment(KEY_PLAY_REQUESTED)
        }
    }
}
