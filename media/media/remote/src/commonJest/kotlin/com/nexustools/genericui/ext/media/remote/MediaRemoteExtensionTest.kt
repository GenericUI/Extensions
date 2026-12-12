package com.nexustools.genericui.ext.media.remote

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.remote.client.RemoteFragment
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.protocol.RemoteBinaryCodecHelpers
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class RecordingRemoteServerSessionBridge : RemoteServerSessionBridge {
    override val sessionId: String = "test-media-session"
    override val clientCapabilities: RemoteClientCapabilitiesSnapshot = RemoteClientCapabilitiesSnapshot()
    val emittedPayloads = mutableListOf<Pair<String, ByteArray>>()
    val sentMessages = mutableListOf<RemoteMessage>()
    private val listeners = linkedMapOf<String, (RemoteEventMessage) -> Unit>()
    private var nextId = 1

    override fun allocateComponentId(prefix: String): String = "$prefix-${nextId++}"
    override fun send(message: RemoteMessage) {
        sentMessages.add(message)
    }
    override fun registerEventListener(componentId: String, listener: (RemoteEventMessage) -> Unit) {
        listeners[componentId] = listener
    }
    override fun unregisterEventListener(componentId: String) {
        listeners.remove(componentId)
    }
    override fun emitCreateComponent(
        componentId: String,
        kind: RemoteComponentKind,
        classPrefix: String,
        htmlTag: String,
        extensionKey: String?,
        initProps: List<RemotePropEntry>
    ) {}
    override fun emitExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {
        emittedPayloads.add(componentId to payload)
    }
}

private class RecordingRemoteClientSessionBridge : RemoteClientSessionBridge {
    val sentExtensionPayloads = mutableListOf<Pair<String, ByteArray>>()
    private val components = linkedMapOf<String, AbstractComponent>()

    fun register(id: String, component: AbstractComponent) {
        components[id] = component
    }

    override fun findComponent(componentId: String): AbstractComponent? = components[componentId]
    override fun sendEvent(event: RemoteEventMessage) {}
    override fun sendExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {
        sentExtensionPayloads.add(componentId to payload)
    }
}

@JestSuite
val mediaRemoteExtensionSuite: JestSuiteNode = jestSuite("MediaRemoteExtensionTest") {

    it("installs MediaRemoteExtension and replicates VideoPlayer playback control and telemetry cleanly", timeoutMs = 15_000L) {
        MediaRemoteExtension.install()
        expect(MediaRemoteExtension.isInstalled()).toBe(true)

        lateinit var serverPlayer: VideoPlayer
        val server = RemoteUiServer(
            config = RemoteServerConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = "media-remote-ep"
            )
        ) {
            object : Fragment() {
                init {
                    pageTitle = "Media Remote"
                    serverPlayer = VideoPlayer("https://example.com/sample.mp4").apply {
                        resizeMode = VideoResizeMode.FILL
                    }
                    addChild(VStack().apply { addChild(serverPlayer) })
                }
            }
        }.start()

        val client = RemoteUiClient(
            RemoteConnectConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = "media-remote-ep"
            ),
            RemoteClientCapabilitiesSnapshot()
        ).connect()

        try {
            val frag = RemoteFragment(client = client)
            val clientPlayer = client.snapshotComponents().values.filterIsInstance<VideoPlayer>().first()
            expect(clientPlayer.sourceUrl).toBe("https://example.com/sample.mp4")

            serverPlayer.setSource("https://example.com/clip2.mp4", MediaSourceOptions(seekOffsetSeconds = 5.0))
            serverPlayer.volume = 0.65f
            serverPlayer.isMuted = true
            serverPlayer.playbackSpeed = 1.5f
            serverPlayer.loop = true

            expect(clientPlayer.sourceUrl).toBe("https://example.com/clip2.mp4")
            expect(clientPlayer.volume).toBe(0.65f)
            expect(clientPlayer.isMuted).toBe(true)
            expect(clientPlayer.playbackSpeed).toBe(1.5f)
            expect(clientPlayer.loop).toBe(true)

            var endedOnServer = false
            serverPlayer.onEnded = { endedOnServer = true }
            clientPlayer.onEnded?.invoke()
            expect(endedOnServer).toBe(true)

            // Initial source assignment + setSource already emitted TELEMETRY_MEDIA_READY updates
            val initialFrameVersion = serverPlayer.videoFrameVersion
            expect(initialFrameVersion >= 2L).toBe(true)
            clientPlayer.onMediaReady?.invoke()
            expect(serverPlayer.videoFrameVersion > initialFrameVersion).toBe(true)
            val afterReadyVersion = serverPlayer.videoFrameVersion
            clientPlayer.onTimeUpdate?.invoke(7.5)
            expect(serverPlayer.videoFrameVersion > afterReadyVersion).toBe(true)
            val afterTimeVersion = serverPlayer.videoFrameVersion
            clientPlayer.notifyBeforeFramePresent(3L, 7500.0)
            expect(serverPlayer.videoFrameVersion > afterTimeVersion).toBe(true)
            expect(serverPlayer.presentedFrameCount).toEqual(3L)

            // attachAudioAnalyzer throws UnsupportedBackendCapabilityException when non-null, detaches cleanly on null
            val analyzer = AudioAnalyzer()
            var analyzerThrew: UnsupportedBackendCapabilityException? = null
            try {
                serverPlayer.attachAudioAnalyzer(analyzer)
            } catch (ex: UnsupportedBackendCapabilityException) {
                analyzerThrew = ex
            }
            expect(analyzerThrew?.capability).toEqual("media.attachAudioAnalyzer")
            expect(analyzerThrew?.backendName).toEqual("Remote")
            serverPlayer.attachAudioAnalyzer(null)
            analyzer.dispose()

            frag.onDestroy()
        } finally {
            client.close()
            server.close()
        }
    }

    it("covers RemoteAudioPlayerNativeImpl, RemoteVideoPlayerNativeImpl, and MediaRemoteCommandCodec round-trips", timeoutMs = 15_000L) {
        val bridge = RecordingRemoteServerSessionBridge()
        val audioPeer = RemoteAudioPlayerNativeImpl("aud-1", bridge)
        val analyzer = AudioAnalyzer()
        var audioAnalyzerEx: UnsupportedBackendCapabilityException? = null
        try {
            audioPeer.attachAudioAnalyzer(analyzer)
        } catch (ex: UnsupportedBackendCapabilityException) {
            audioAnalyzerEx = ex
        }
        expect(audioAnalyzerEx?.capability).toEqual("media.attachAudioAnalyzer")
        expect(audioAnalyzerEx?.backendName).toEqual("Remote")
        audioPeer.attachAudioAnalyzer(null)
        analyzer.dispose()

        var audioReady = false
        var audioDur = 0.0
        var audioTime = 0.0
        var audioEnded = false
        var audioErr = ""
        audioPeer.setOnMediaReady { audioReady = true }
        audioPeer.setOnDurationChanged { audioDur = it }
        audioPeer.setOnTimeUpdate { audioTime = it }
        audioPeer.setOnEnded { audioEnded = true }
        audioPeer.setOnError { audioErr = it }

        audioPeer.setSource("https://example.com/a.mp3", MediaSourceOptions(seekOffsetSeconds = 2.0))
        audioPeer.play()
        expect(audioPeer.isPlaying()).toBe(true)
        audioPeer.seekTo(14.0)
        expect(audioPeer.getCurrentTimeSeconds()).toEqual(14.0)
        audioPeer.setVolume(0.4f)
        expect(audioPeer.getVolume()).toEqual(0.4f)
        audioPeer.setPreloadMode(MediaPreloadMode.METADATA)
        expect(audioPeer.getPreloadMode()).toEqual(MediaPreloadMode.METADATA)
        audioPeer.setAdaptivePreloadBufferingEnabled(false)
        expect(audioPeer.isAdaptivePreloadBufferingEnabled()).toBe(false)
        audioPeer.setKeepScreenOn(false)
        expect(audioPeer.isKeepScreenOn()).toBe(false)
        audioPeer.pause()
        expect(audioPeer.isPlaying()).toBe(false)
        audioPeer.stop()
        expect(audioPeer.getCurrentTimeSeconds()).toEqual(0.0)

        audioPeer.handleTelemetry(MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.TELEMETRY_MEDIA_READY))
        audioPeer.handleTelemetry(MediaRemoteCommandCodec.encodeDouble(MediaRemoteCommandOp.TELEMETRY_DURATION_CHANGED, 90.0))
        audioPeer.handleTelemetry(MediaRemoteCommandCodec.encodeDouble(MediaRemoteCommandOp.TELEMETRY_TIME_UPDATE, 22.5))
        audioPeer.handleTelemetry(MediaRemoteCommandCodec.encodeBoolean(MediaRemoteCommandOp.TELEMETRY_PLAYING_STATE, true))
        audioPeer.handleTelemetry(MediaRemoteCommandCodec.encodeString(MediaRemoteCommandOp.TELEMETRY_ERROR, "Audio failure"))
        audioPeer.handleTelemetry(MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.TELEMETRY_ENDED))
        expect(audioReady).toBe(true)
        expect(audioDur).toEqual(90.0)
        expect(audioTime).toEqual(22.5)
        expect(audioErr).toEqual("Audio failure")
        expect(audioEnded).toBe(true)
        expect(audioPeer.isPlaying()).toBe(false)
        audioPeer.dispose()

        // Codec coverage for subtitle/resize/preload/frame ops and invalid opcodes
        val subPayload = MediaRemoteCommandCodec.encodeAddExternalSubtitle("English", "en", "https://example.com/en.vtt")
        MediaRemoteCommandCodec.decode(subPayload) { op, r ->
            expect(op).toEqual(MediaRemoteCommandOp.ADD_EXTERNAL_SUBTITLE)
            expect(RemoteBinaryCodecHelpers.readUtf8(r)).toEqual("English")
            expect(RemoteBinaryCodecHelpers.readUtf8(r)).toEqual("en")
            expect(RemoteBinaryCodecHelpers.readUtf8(r)).toEqual("https://example.com/en.vtt")
        }
        MediaRemoteCommandCodec.decode(MediaRemoteCommandCodec.encodeString(MediaRemoteCommandOp.SET_RESIZE_MODE, "UNKNOWN")) { _, r ->
            expect(MediaRemoteCommandCodec.readResizeMode(r)).toEqual(VideoResizeMode.FIT)
        }
        MediaRemoteCommandCodec.decode(MediaRemoteCommandCodec.encodeString(MediaRemoteCommandOp.SET_PRELOAD_MODE, null)) { _, r ->
            expect(MediaRemoteCommandCodec.readPreloadMode(r)).toEqual(MediaPreloadMode.AUTO)
        }
        MediaRemoteCommandCodec.decode(MediaRemoteCommandCodec.encodeFramePresented(7L, 1234.5)) { op, r ->
            expect(op).toEqual(MediaRemoteCommandOp.TELEMETRY_FRAME_PRESENTED)
            expect(r.nextLong()).toEqual(7L)
            expect(r.nextDouble()).toEqual(1234.5)
        }

        var unknownOpThrew = false
        try {
            MediaRemoteCommandOp.fromCode(127.toByte())
        } catch (_: IllegalArgumentException) {
            unknownOpThrew = true
        }
        expect(unknownOpThrew).toBe(true)
    }

    it("exercises RemoteVideoPlayerNativeImpl controls/telemetry, RemoteAudioPlayerNativeImpl gaps, and MediaRemoteProxyHandler ops", timeoutMs = 15_000L) {
        val serverBridge = RecordingRemoteServerSessionBridge()
        val videoPeer = RemoteVideoPlayerNativeImpl("vid-direct", "https://example.com/init.mp4", serverBridge)
        expect(videoPeer.videoFrameVersion).toEqual(0L)

        var lastTime = -1.0
        var lastDur = -1.0
        var ended = false
        var bufChanged = false
        var bufStateChanged = false
        var errMsg = ""
        var playingState: Boolean? = null
        var ready = false
        var presentedIdx = -1L
        videoPeer.setOnTimeUpdate { lastTime = it }
        videoPeer.setOnDurationChanged { lastDur = it }
        videoPeer.setOnEnded { ended = true }
        videoPeer.setOnBufferingChanged { bufChanged = it }
        videoPeer.setOnBufferingStateChanged { bufStateChanged = it }
        videoPeer.setOnBufferedRangesChanged {}
        videoPeer.setOnTracksChanged {}
        videoPeer.setOnError { errMsg = it }
        videoPeer.setOnPlayingStateChanged { playingState = it }
        videoPeer.setOnMediaReady { ready = true }
        videoPeer.setOnBeforeFramePresent { idx, _ -> presentedIdx = idx }

        videoPeer.setSource("https://example.com/v.mp4", MediaSourceOptions(seekOffsetSeconds = 1.5, durationOverrideSeconds = 120.0))
        expect(videoPeer.getDurationSeconds()).toEqual(120.0)
        videoPeer.play()
        expect(videoPeer.isPlaying()).toBe(true)
        expect(playingState).toEqual(true)
        videoPeer.seekTo(12.0)
        expect(videoPeer.getCurrentTimeSeconds()).toEqual(12.0)
        videoPeer.setPlaybackSpeed(1.5f)
        expect(videoPeer.getPlaybackSpeed()).toEqual(1.5f)
        videoPeer.setVolume(0.75f)
        expect(videoPeer.getVolume()).toEqual(0.75f)
        videoPeer.setMuted(true)
        expect(videoPeer.isMuted()).toBe(true)
        videoPeer.setResizeMode(VideoResizeMode.STRETCH)
        expect(videoPeer.getResizeMode()).toEqual(VideoResizeMode.STRETCH)
        expect(videoPeer.getAudioTracks().isEmpty()).toBe(true)
        expect(videoPeer.selectAudioTrack("a-0")).toBe(true)
        expect(videoPeer.getSubtitleTracks().isEmpty()).toBe(true)
        videoPeer.addExternalSubtitleTrack("EN", "en", "https://example.com/en.vtt")
        expect(videoPeer.selectSubtitleTrack("sub-0")).toBe(true)
        videoPeer.setPreloadMode(MediaPreloadMode.METADATA)
        expect(videoPeer.getPreloadMode()).toEqual(MediaPreloadMode.METADATA)
        videoPeer.setAdaptivePreloadBufferingEnabled(false)
        expect(videoPeer.isAdaptivePreloadBufferingEnabled()).toBe(false)
        videoPeer.setAntialiasing(false)
        expect(videoPeer.isAntialiasing()).toBe(false)
        videoPeer.setInternalSubtitlesEnabled(false)
        expect(videoPeer.isInternalSubtitlesEnabled()).toBe(false)
        videoPeer.setKeepScreenOn(false)
        expect(videoPeer.isKeepScreenOn()).toBe(false)
        videoPeer.setLoop(true)
        expect(videoPeer.isLoop()).toBe(true)
        videoPeer.pause()
        expect(videoPeer.isPlaying()).toBe(false)
        videoPeer.stop()
        expect(videoPeer.getCurrentTimeSeconds()).toEqual(0.0)

        videoPeer.handleTelemetry(MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.TELEMETRY_MEDIA_READY))
        videoPeer.handleTelemetry(MediaRemoteCommandCodec.encodeDouble(MediaRemoteCommandOp.TELEMETRY_DURATION_CHANGED, 140.0))
        videoPeer.handleTelemetry(MediaRemoteCommandCodec.encodeBoolean(MediaRemoteCommandOp.TELEMETRY_PLAYING_STATE, true))
        videoPeer.handleTelemetry(MediaRemoteCommandCodec.encodeBoolean(MediaRemoteCommandOp.TELEMETRY_BUFFERING_STATE, true))
        videoPeer.handleTelemetry(MediaRemoteCommandCodec.encodeDouble(MediaRemoteCommandOp.TELEMETRY_TIME_UPDATE, 33.5))
        videoPeer.handleTelemetry(MediaRemoteCommandCodec.encodeFramePresented(9L, 33500.0))
        videoPeer.handleTelemetry(MediaRemoteCommandCodec.encodeString(MediaRemoteCommandOp.TELEMETRY_ERROR, "Codec failure"))
        videoPeer.handleTelemetry(MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.TELEMETRY_ENDED))
        videoPeer.handleTelemetry(MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.PLAY)) // hits else branch
        expect(ready).toBe(true)
        expect(videoPeer.isMediaReady()).toBe(true)
        expect(lastDur).toEqual(140.0)
        expect(lastTime).toEqual(33.5)
        expect(bufChanged).toBe(true)
        expect(bufStateChanged).toBe(true)
        expect(presentedIdx).toEqual(9L)
        expect(videoPeer.getPresentedFrameCount()).toEqual(9L)
        expect(videoPeer.videoFrameVersion).toEqual(3L)
        expect(errMsg).toEqual("Codec failure")
        expect(ended).toBe(true)
        videoPeer.dispose()

        // Uncovered RemoteAudioPlayerNativeImpl branches
        val audioPeer = RemoteAudioPlayerNativeImpl("aud-2", serverBridge)
        var audioPlaying: Boolean? = null
        audioPeer.setOnPlayingStateChanged { audioPlaying = it }
        expect(audioPeer.isMediaReady()).toBe(false)
        audioPeer.handleTelemetry(MediaRemoteCommandCodec.encodeDouble(MediaRemoteCommandOp.TELEMETRY_DURATION_CHANGED, 64.0))
        audioPeer.handleTelemetry(MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.TELEMETRY_MEDIA_READY))
        audioPeer.handleTelemetry(MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.PLAY)) // hits else branch
        expect(audioPeer.getDurationSeconds()).toEqual(64.0)
        expect(audioPeer.isMediaReady()).toBe(true)
        audioPeer.play()
        expect(audioPlaying).toEqual(true)
        audioPeer.dispose()

        // MediaRemoteProxyHandler client/server branches
        val proxy = MediaRemoteProxyHandler()
        val nonVideo = Container("not-video")
        expect(proxy.supportsServerComponent(nonVideo)).toBe(false)
        expect(proxy.createServerNativeImpl(nonVideo, serverBridge)).toBeNull()

        val clientBridge = RecordingRemoteClientSessionBridge()
        val clientComp = proxy.createClientComponent(
            componentId = "vid-client",
            classPrefix = "gui-video",
            htmlTag = "video",
            initProps = listOf(RemotePropEntry.ofString("sourceUrl", "https://example.com/c.mp4")),
            session = clientBridge
        ) as VideoPlayer
        clientBridge.register("vid-client", clientComp)
        clientComp.onDurationChanged?.invoke(55.0)
        clientComp.onPlayingStateChanged?.invoke(true)
        clientComp.onBufferingStateChanged?.invoke(true)
        clientComp.onError?.invoke("Client error")

        proxy.handleClientExtensionCommand("vid-client", clientComp, MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.PLAY), clientBridge)
        expect(clientComp.isPlaying).toBe(true)
        proxy.handleClientExtensionCommand("vid-client", clientComp, MediaRemoteCommandCodec.encodeDouble(MediaRemoteCommandOp.SEEK_TO, 9.5), clientBridge)
        expect(clientComp.currentTimeSeconds).toEqual(9.5)
        proxy.handleClientExtensionCommand("vid-client", clientComp, MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.PAUSE), clientBridge)
        expect(clientComp.isPlaying).toBe(false)
        proxy.handleClientExtensionCommand("vid-client", clientComp, MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.STOP), clientBridge)
        expect(clientComp.currentTimeSeconds).toEqual(0.0)
        proxy.handleClientExtensionCommand("vid-client", clientComp, MediaRemoteCommandCodec.encodeString(MediaRemoteCommandOp.SELECT_AUDIO_TRACK, "index:0"), clientBridge)
        proxy.handleClientExtensionCommand("vid-client", clientComp, MediaRemoteCommandCodec.encodeAddExternalSubtitle("FR", "fr", "https://example.com/fr.vtt"), clientBridge)
        proxy.handleClientExtensionCommand("vid-client", clientComp, MediaRemoteCommandCodec.encodeString(MediaRemoteCommandOp.SELECT_SUBTITLE_TRACK, "sub-0"), clientBridge)
        proxy.handleClientExtensionCommand("vid-client", clientComp, MediaRemoteCommandCodec.encodeBoolean(MediaRemoteCommandOp.SET_INTERNAL_SUBTITLES_ENABLED, false), clientBridge)
        expect(clientComp.internalSubtitlesEnabled).toBe(false)
        proxy.handleClientExtensionCommand("vid-client", clientComp, MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.TELEMETRY_ENDED), clientBridge)
        expect(clientBridge.sentExtensionPayloads.size >= 4).toBe(true)
        clientComp.dispose()
        nonVideo.dispose()
    }
}
