package com.nexustools.genericui.ext.media.remote

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemoteBinaryCodecHelpers
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteComponentProxyHandler
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.media.VideoPlayerNativeImpl

/**
 * [RemoteComponentProxyHandler] replicating [VideoPlayer] playback control and telemetry cleanly
 * over binary extension frames (never streaming decoded video frames).
 */
class MediaRemoteProxyHandler : RemoteComponentProxyHandler {
    override val extensionKey: String
        get() = MediaRemoteExtension.EXTENSION_KEY

    override fun supportsServerComponent(component: AbstractComponent): Boolean =
        component is VideoPlayer

    override fun createServerNativeImpl(
        component: AbstractComponent,
        session: RemoteServerSessionBridge
    ): NativeImpl<*>? {
        if (component !is VideoPlayer) return null
        val id = session.allocateComponentId("vid")
        val impl = RemoteVideoPlayerNativeImpl(
            componentId = id,
            initialSourceUrl = component.sourceUrl,
            session = session
        )
        registerServerPeer(id, impl)
        return impl
    }

    override fun createClientComponent(
        componentId: String,
        classPrefix: String,
        htmlTag: String,
        initProps: List<RemotePropEntry>,
        session: RemoteClientSessionBridge
    ): AbstractComponent {
        val initialSource = initProps.firstOrNull { it.key == "sourceUrl" }?.stringValue
        return VideoPlayer(sourceUrl = initialSource).also { player ->
            player.onTimeUpdate = { t ->
                session.sendExtensionCommand(
                    MediaRemoteExtension.EXTENSION_KEY,
                    componentId,
                    MediaRemoteCommandCodec.encodeDouble(MediaRemoteCommandOp.TELEMETRY_TIME_UPDATE, t)
                )
            }
            player.onDurationChanged = { d ->
                session.sendExtensionCommand(
                    MediaRemoteExtension.EXTENSION_KEY,
                    componentId,
                    MediaRemoteCommandCodec.encodeDouble(MediaRemoteCommandOp.TELEMETRY_DURATION_CHANGED, d)
                )
            }
            player.onPlayingStateChanged = { p ->
                session.sendExtensionCommand(
                    MediaRemoteExtension.EXTENSION_KEY,
                    componentId,
                    MediaRemoteCommandCodec.encodeBoolean(MediaRemoteCommandOp.TELEMETRY_PLAYING_STATE, p)
                )
            }
            player.onBufferingStateChanged = { b ->
                session.sendExtensionCommand(
                    MediaRemoteExtension.EXTENSION_KEY,
                    componentId,
                    MediaRemoteCommandCodec.encodeBoolean(MediaRemoteCommandOp.TELEMETRY_BUFFERING_STATE, b)
                )
            }
            player.onMediaReady = {
                session.sendExtensionCommand(
                    MediaRemoteExtension.EXTENSION_KEY,
                    componentId,
                    MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.TELEMETRY_MEDIA_READY)
                )
            }
            player.onEnded = {
                session.sendExtensionCommand(
                    MediaRemoteExtension.EXTENSION_KEY,
                    componentId,
                    MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.TELEMETRY_ENDED)
                )
            }
            player.onError = { msg ->
                session.sendExtensionCommand(
                    MediaRemoteExtension.EXTENSION_KEY,
                    componentId,
                    MediaRemoteCommandCodec.encodeString(MediaRemoteCommandOp.TELEMETRY_ERROR, msg)
                )
            }
            player.addBeforeFramePresentListener { frameIndex, timestampMs ->
                session.sendExtensionCommand(
                    MediaRemoteExtension.EXTENSION_KEY,
                    componentId,
                    MediaRemoteCommandCodec.encodeFramePresented(frameIndex, timestampMs)
                )
            }
        }
    }

    override fun handleClientExtensionCommand(
        componentId: String,
        component: AbstractComponent,
        payload: ByteArray,
        session: RemoteClientSessionBridge
    ) {
        val player = component as? VideoPlayer ?: return
        MediaRemoteCommandCodec.decode(payload) { op, reader ->
            when (op) {
                MediaRemoteCommandOp.SET_SOURCE -> {
                    val url = RemoteBinaryCodecHelpers.readUtf8(reader)
                    val seekOffset = reader.nextDouble()
                    val hasDur = reader.nextBoolean()
                    val dur = if (hasDur) reader.nextDouble() else null
                    val timelineOriginIsSeekOffset = reader.nextBoolean()
                    val byteRangeSeekable = reader.nextBoolean()
                    val primeInitialFrame = reader.nextBoolean()
                    player.setSource(
                        url,
                        MediaSourceOptions(
                            seekOffsetSeconds = seekOffset,
                            durationOverrideSeconds = dur,
                            timelineOriginIsSeekOffset = timelineOriginIsSeekOffset,
                            byteRangeSeekable = byteRangeSeekable,
                            primeInitialFrame = primeInitialFrame
                        )
                    )
                }
                MediaRemoteCommandOp.PLAY -> player.play()
                MediaRemoteCommandOp.PAUSE -> player.pause()
                MediaRemoteCommandOp.STOP -> player.stop()
                MediaRemoteCommandOp.SEEK_TO -> player.seekTo(reader.nextDouble())
                MediaRemoteCommandOp.SET_PLAYBACK_SPEED -> player.playbackSpeed = reader.nextFloat()
                MediaRemoteCommandOp.SET_VOLUME -> player.volume = reader.nextFloat()
                MediaRemoteCommandOp.SET_MUTED -> player.isMuted = reader.nextBoolean()
                MediaRemoteCommandOp.SET_RESIZE_MODE -> player.resizeMode = MediaRemoteCommandCodec.readResizeMode(reader)
                MediaRemoteCommandOp.SET_PRELOAD_MODE -> player.preloadMode = MediaRemoteCommandCodec.readPreloadMode(reader)
                MediaRemoteCommandOp.SET_LOOP -> {
                    player.loop = reader.nextBoolean()
                }
                MediaRemoteCommandOp.SELECT_AUDIO_TRACK -> {
                    val id = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
                    if (id != null) player.selectAudioTrack(id)
                }
                MediaRemoteCommandOp.ADD_EXTERNAL_SUBTITLE -> {
                    val label = RemoteBinaryCodecHelpers.readUtf8(reader)
                    val lang = RemoteBinaryCodecHelpers.readUtf8(reader)
                    val url = RemoteBinaryCodecHelpers.readUtf8(reader)
                    player.addExternalSubtitleTrack(label, lang, url)
                }
                MediaRemoteCommandOp.SELECT_SUBTITLE_TRACK -> {
                    player.selectSubtitleTrack(RemoteBinaryCodecHelpers.readNullableUtf8(reader))
                }
                MediaRemoteCommandOp.SET_INTERNAL_SUBTITLES_ENABLED -> {
                    player.internalSubtitlesEnabled = reader.nextBoolean()
                }
                else -> Unit
            }
        }
    }

    override fun handleServerExtensionCommand(
        componentId: String,
        payload: ByteArray,
        session: RemoteServerSessionBridge
    ) {
        serverVideoPeers[componentId]?.handleTelemetry(payload)
    }

    companion object {
        private val serverVideoPeers = linkedMapOf<String, RemoteVideoPlayerNativeImpl>()

        internal fun registerServerPeer(componentId: String, peer: RemoteVideoPlayerNativeImpl) {
            serverVideoPeers[componentId] = peer
        }

        internal fun unregisterServerPeer(componentId: String) {
            serverVideoPeers.remove(componentId)
        }
    }
}
