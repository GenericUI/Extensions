package com.nexustools.genericui.android

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import com.nexustools.genericui.component.media.MediaCapabilitiesReport
import com.nexustools.genericui.enums.media.AudioCodec
import com.nexustools.genericui.enums.media.CodecSupportLevel
import com.nexustools.genericui.enums.media.MediaContainer
import com.nexustools.genericui.enums.media.VideoCodec
import com.nexustools.genericui.ext.media.CachingMediaCodecSupportProvider
import java.util.concurrent.ConcurrentHashMap

private val catchLogger = NullLogger("genericui:media")

/**
 * Android [CachingMediaCodecSupportProvider] querying `MediaCodecList(MediaCodecList.ALL_CODECS)`
 * directly with zero player or `TextureView` instantiation.
 */
class AndroidMediaCodecSupportProvider : CachingMediaCodecSupportProvider() {

    private val cachedCodecInfos: Array<MediaCodecInfo> by lazy {
        try {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos ?: emptyArray()
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
            emptyArray()
        }
    }

    private val cachedSupportByMimeKey = ConcurrentHashMap<String, CodecSupportLevel>()

    private fun queryDecoderSupportLevel(mimeTypes: Set<String>): CodecSupportLevel {
        val key = mimeTypes.map { it.lowercase() }.sorted().joinToString("|")
        return cachedSupportByMimeKey.getOrPut(key) {
            try {
                var foundSoftware = false
                for (info in cachedCodecInfos) {
                    if (info.isEncoder) continue
                    val supported = info.supportedTypes ?: continue
                    val matches = supported.any { supportedMime ->
                        mimeTypes.any { targetMime -> supportedMime.equals(targetMime, ignoreCase = true) }
                    }
                    if (matches) {
                        val isHardware = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            info.isHardwareAccelerated
                        } else {
                            val lowerName = info.name.lowercase()
                            !lowerName.startsWith("omx.google.") &&
                                !lowerName.startsWith("c2.android.") &&
                                !lowerName.contains(".sw.")
                        }
                        if (isHardware) {
                            return@getOrPut CodecSupportLevel.HARDWARE_ACCELERATED
                        }
                        foundSoftware = true
                    }
                }
                if (foundSoftware) CodecSupportLevel.SOFTWARE_ONLY else CodecSupportLevel.UNSUPPORTED
            } catch (caughtEx2: Throwable) {
                if (caughtEx2 is CancellationException) throw caughtEx2
                if (caughtEx2 is Error) throw caughtEx2
                catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
                CodecSupportLevel.UNSUPPORTED
            }
        }
    }

    override fun probeVideoCodecSupported(codec: VideoCodec): Boolean =
        queryDecoderSupportLevel(codec.mimeTypes) != CodecSupportLevel.UNSUPPORTED

    override fun probeAudioCodecSupported(codec: AudioCodec): Boolean =
        queryDecoderSupportLevel(codec.mimeTypes) != CodecSupportLevel.UNSUPPORTED

    private fun hasDecoderSupportingProfile(mimeTypes: Set<String>, targetProfiles: Set<Int>): Boolean {
        if (targetProfiles.isEmpty()) return false
        return try {
            for (info in cachedCodecInfos) {
                if (info.isEncoder) continue
                val supported = info.supportedTypes ?: continue
                for (supportedMime in supported) {
                    if (mimeTypes.any { it.equals(supportedMime, ignoreCase = true) }) {
                        val caps = try {
                            info.getCapabilitiesForType(supportedMime)
                        } catch (caughtEx3: Throwable) {
                            if (caughtEx3 is CancellationException) throw caughtEx3
                            if (caughtEx3 is Error) throw caughtEx3
                            catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
                            null
                        } ?: continue
                        val levels = caps.profileLevels ?: continue
                        if (levels.any { it.profile in targetProfiles }) {
                            return true
                        }
                    }
                }
            }
            false
        } catch (caughtEx4: Throwable) {
            if (caughtEx4 is CancellationException) throw caughtEx4
            if (caughtEx4 is Error) throw caughtEx4
            catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}")
            false
        }
    }

    private fun supportsHdr10Decoding(): Boolean {
        val hevcProfiles = buildSet {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                add(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10)
            } else {
                add(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus)
            }
        }
        if (hasDecoderSupportingProfile(VideoCodec.HEVC.mimeTypes, hevcProfiles)) return true
        val vp9Profiles = buildSet {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                add(MediaCodecInfo.CodecProfileLevel.VP9Profile2HDR)
                add(MediaCodecInfo.CodecProfileLevel.VP9Profile3HDR)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaCodecInfo.CodecProfileLevel.VP9Profile2HDR10Plus)
                add(MediaCodecInfo.CodecProfileLevel.VP9Profile3HDR10Plus)
            }
        }
        if (hasDecoderSupportingProfile(VideoCodec.VP9.mimeTypes, vp9Profiles)) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val av1Profiles = setOf(
                MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10,
                MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10Plus
            )
            if (hasDecoderSupportingProfile(VideoCodec.AV1.mimeTypes, av1Profiles)) return true
        }
        return false
    }

    private fun supportsHlgDecoding(): Boolean {
        if (supportsHdr10Decoding()) return true
        if (hasDecoderSupportingProfile(VideoCodec.HEVC.mimeTypes, setOf(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10))) {
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            if (hasDecoderSupportingProfile(
                    VideoCodec.VP9.mimeTypes,
                    setOf(MediaCodecInfo.CodecProfileLevel.VP9Profile2, MediaCodecInfo.CodecProfileLevel.VP9Profile3)
                )
            ) {
                return true
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (hasDecoderSupportingProfile(VideoCodec.AV1.mimeTypes, setOf(MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10))) {
                return true
            }
        }
        return false
    }

    private fun probeHighBitDepthVideoCodecs(): Set<VideoCodec> = buildSet {
        val hevcProfiles = buildSet {
            add(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                add(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus)
            }
        }
        if (hasDecoderSupportingProfile(VideoCodec.HEVC.mimeTypes, hevcProfiles)) {
            add(VideoCodec.HEVC)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val vp9Profiles = buildSet {
                add(MediaCodecInfo.CodecProfileLevel.VP9Profile2)
                add(MediaCodecInfo.CodecProfileLevel.VP9Profile3)
                add(MediaCodecInfo.CodecProfileLevel.VP9Profile2HDR)
                add(MediaCodecInfo.CodecProfileLevel.VP9Profile3HDR)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaCodecInfo.CodecProfileLevel.VP9Profile2HDR10Plus)
                    add(MediaCodecInfo.CodecProfileLevel.VP9Profile3HDR10Plus)
                }
            }
            if (hasDecoderSupportingProfile(VideoCodec.VP9.mimeTypes, vp9Profiles)) {
                add(VideoCodec.VP9)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val av1Profiles = setOf(
                MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10,
                MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10,
                MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10Plus
            )
            if (hasDecoderSupportingProfile(VideoCodec.AV1.mimeTypes, av1Profiles)) {
                add(VideoCodec.AV1)
            }
        }
        if (hasDecoderSupportingProfile(VideoCodec.H264.mimeTypes, setOf(MediaCodecInfo.CodecProfileLevel.AVCProfileHigh10))) {
            add(VideoCodec.H264)
        }
    }

    override fun probeMediaCapabilities(): MediaCapabilitiesReport {
        val videoMap = linkedMapOf<VideoCodec, CodecSupportLevel>()
        for (codec in VideoCodec.entries) {
            val level = queryDecoderSupportLevel(codec.mimeTypes)
            if (level != CodecSupportLevel.UNSUPPORTED) {
                videoMap[codec] = level
            }
        }
        val audioMap = linkedMapOf<AudioCodec, CodecSupportLevel>()
        for (codec in AudioCodec.entries) {
            val level = queryDecoderSupportLevel(codec.mimeTypes)
            if (level != CodecSupportLevel.UNSUPPORTED) {
                audioMap[codec] = level
            }
        }
        return MediaCapabilitiesReport(
            videoCodecs = videoMap,
            audioCodecs = audioMap,
            containers = setOf(
                MediaContainer.MP4,
                MediaContainer.MOV,
                MediaContainer.MKV,
                MediaContainer.WEBM,
                MediaContainer.AVI,
                MediaContainer.MPEG_TS,
                MediaContainer.OGG,
                MediaContainer.FLV,
                MediaContainer.HLS,
                MediaContainer.DASH
            ),
            supportsHdr10 = supportsHdr10Decoding(),
            supportsHlg = supportsHlgDecoding(),
            supportsDolbyVision = queryDecoderSupportLevel(setOf("video/dolby-vision")) != CodecSupportLevel.UNSUPPORTED,
            supportsSurround51 = AudioCodec.AC3 in audioMap || AudioCodec.EAC3 in audioMap || AudioCodec.AAC in audioMap,
            supportsSurround71 = AudioCodec.EAC3 in audioMap || AudioCodec.TRUEHD in audioMap || AudioCodec.DTS_HD in audioMap,
            supportsAudioTrackSelection = true,
            supportsSubtitleTrackSelection = true,
            hardwareAccelerationBackend = "Android Media3 ExoPlayer / TextureView",
            highBitDepthVideoCodecs = probeHighBitDepthVideoCodecs()
        )
    }
}
