package com.nexustools.genericui.ext.media

import com.nexustools.genericui.component.media.MediaCapabilitiesReport
import com.nexustools.genericui.enums.media.AudioCodec
import com.nexustools.genericui.enums.media.CodecSupportLevel
import com.nexustools.genericui.enums.media.MediaContainer
import com.nexustools.genericui.enums.media.VideoCodec
import com.nexustools.genericui.ext.media.vlc.VlcHardwareDecodeMode
import com.nexustools.genericui.ext.media.vlc.VlcVideoRendererMode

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
    } catch (_: Throwable) {
        false
    }

    fun isHardwareDecodeActive(): Boolean {
        if (!isRuntimeAvailable()) return false
        val configuredMode = try {
            hardwareDecodeModeProbe()
        } catch (_: Throwable) {
            VlcHardwareDecodeMode.NONE
        }
        if (configuredMode == VlcHardwareDecodeMode.NONE) return false
        val supportedModes = try {
            supportedHardwareModesProbe()
        } catch (_: Throwable) {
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
        } catch (_: Throwable) {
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
