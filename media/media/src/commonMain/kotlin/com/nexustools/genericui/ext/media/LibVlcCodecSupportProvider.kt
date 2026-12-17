package com.nexustools.genericui.ext.media

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.component.media.MediaCapabilitiesReport
import com.nexustools.genericui.enums.media.AudioCodec
import com.nexustools.genericui.enums.media.CodecSupportLevel
import com.nexustools.genericui.enums.media.MediaContainer
import com.nexustools.genericui.enums.media.VideoCodec
import com.nexustools.genericui.ext.media.vlc.VlcHardwareDecodeMode
import com.nexustools.genericui.ext.media.vlc.VlcVideoRendererMode

private val catchLogger = NullLogger("genericui:media")

/**
 * [MediaCodecSupportProvider] for LibVLC backends (`desktop` and `swing`) that probes live
 * LibVLC runtime availability and active hardware-decode / video-renderer capabilities without
 * instantiating any player widget or window surface.
 *
 * When the LibVLC runtime is unavailable on the host, all codecs and containers report
 * [CodecSupportLevel.UNSUPPORTED] (`false` / empty sets). When available, only hardware-decodable
 * codecs report [CodecSupportLevel.HARDWARE_ACCELERATED` when hardware acceleration is enabled;
 * software-only codecs and audio codecs report [CodecSupportLevel.SOFTWARE_ONLY].
 */
open class LibVlcCodecSupportProvider(
    private val hardwareAccelerationBackend: String = DEFAULT_BACKEND_NAME,
    private val runtimeAvailabilityProbe: () -> Boolean = { false },
    private val hardwareDecodeModeProbe: () -> VlcHardwareDecodeMode = { MediaExtension.vlcConfiguration.hardwareDecode },
    private val supportedHardwareModesProbe: () -> List<VlcHardwareDecodeMode> = {
        MediaExtension.listSupportedVlcHardwareDecodeModes()
    },
    private val videoRendererProbe: () -> VlcVideoRendererMode = { MediaExtension.vlcConfiguration.videoRenderer }
) : MediaCodecSupportProvider {

    fun isRuntimeAvailable(): Boolean = try {
        runtimeAvailabilityProbe()
    } catch (caughtEx1: Throwable) {
        if (caughtEx1 is CancellationException) throw caughtEx1
        if (caughtEx1 is Error) throw caughtEx1
        catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        false
    }

    fun isHardwareDecodeActive(): Boolean {
        if (!isRuntimeAvailable()) return false
        val configuredMode = try {
            hardwareDecodeModeProbe()
        } catch (caughtEx2: Throwable) {
            if (caughtEx2 is CancellationException) throw caughtEx2
            if (caughtEx2 is Error) throw caughtEx2
            catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
            VlcHardwareDecodeMode.NONE
        }
        if (configuredMode == VlcHardwareDecodeMode.NONE) return false
        val supportedModes = try {
            supportedHardwareModesProbe()
        } catch (caughtEx3: Throwable) {
            if (caughtEx3 is CancellationException) throw caughtEx3
            if (caughtEx3 is Error) throw caughtEx3
            catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
            emptyList()
        }
        return supportedModes.isEmpty() ||
            supportedModes.any { it != VlcHardwareDecodeMode.NONE && it != VlcHardwareDecodeMode.ANY }
    }

    override fun queryMediaCapabilities(): MediaCapabilitiesReport {
        if (!isRuntimeAvailable()) {
            return MediaCapabilitiesReport(
                videoCodecs = emptyMap(),
                audioCodecs = emptyMap(),
                containers = emptySet(),
                maxWidth = 0,
                maxHeight = 0,
                maxFrameRate = 0,
                supportsHdr10 = false,
                supportsHlg = false,
                supportsDolbyVision = false,
                supportsSurround51 = false,
                supportsSurround71 = false,
                supportsAudioTrackSelection = false,
                supportsSubtitleTrackSelection = false,
                hardwareAccelerationBackend = "Unavailable ($hardwareAccelerationBackend)"
            )
        }
        val hwActive = isHardwareDecodeActive()
        val renderer = try {
            videoRendererProbe()
        } catch (caughtEx4: Throwable) {
            if (caughtEx4 is CancellationException) throw caughtEx4
            if (caughtEx4 is Error) throw caughtEx4
            catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}")
            VlcVideoRendererMode.AUTO
        }
        val supportsHdrOutput = renderer != VlcVideoRendererMode.RV16 && renderer != VlcVideoRendererMode.RV32
        val videoMap = VideoCodec.entries.associateWith { codec ->
            if (hwActive && codec in HARDWARE_DECODABLE_VIDEO_CODECS) {
                CodecSupportLevel.HARDWARE_ACCELERATED
            } else {
                CodecSupportLevel.SOFTWARE_ONLY
            }
        }
        val audioMap = AudioCodec.entries.associateWith { CodecSupportLevel.SOFTWARE_ONLY }
        val backendLabel = if (hwActive) {
            hardwareAccelerationBackend
        } else {
            "$hardwareAccelerationBackend (Software)"
        }
        return MediaCapabilitiesReport(
            videoCodecs = videoMap,
            audioCodecs = audioMap,
            containers = ALL_CONTAINERS,
            supportsHdr10 = supportsHdrOutput,
            supportsHlg = supportsHdrOutput,
            supportsDolbyVision = false,
            supportsSurround51 = true,
            supportsSurround71 = true,
            supportsAudioTrackSelection = true,
            supportsSubtitleTrackSelection = true,
            hardwareAccelerationBackend = backendLabel
        )
    }

    override fun isVideoCodecSupported(codec: VideoCodec): Boolean = isRuntimeAvailable()

    override fun isAudioCodecSupported(codec: AudioCodec): Boolean = isRuntimeAvailable()

    override fun getSupportedVideoCodecs(): Set<VideoCodec> =
        if (isRuntimeAvailable()) ALL_VIDEO_CODECS else emptySet()

    override fun getSupportedAudioCodecs(): Set<AudioCodec> =
        if (isRuntimeAvailable()) ALL_AUDIO_CODECS else emptySet()

    override fun supportsAudioTrackSelection(): Boolean = isRuntimeAvailable()

    override fun supportsSubtitleTrackSelection(): Boolean = isRuntimeAvailable()

    companion object {
        private const val DEFAULT_BACKEND_NAME: String = "libvlc"

        val ALL_VIDEO_CODECS: Set<VideoCodec> = VideoCodec.entries.toSet()
        val ALL_AUDIO_CODECS: Set<AudioCodec> = AudioCodec.entries.toSet()
        val ALL_CONTAINERS: Set<MediaContainer> = MediaContainer.entries.toSet()

        val HARDWARE_DECODABLE_VIDEO_CODECS: Set<VideoCodec> = setOf(
            VideoCodec.H264,
            VideoCodec.HEVC,
            VideoCodec.VP8,
            VideoCodec.VP9,
            VideoCodec.AV1,
            VideoCodec.MPEG2,
            VideoCodec.MPEG4,
            VideoCodec.VC1
        )
    }
}
