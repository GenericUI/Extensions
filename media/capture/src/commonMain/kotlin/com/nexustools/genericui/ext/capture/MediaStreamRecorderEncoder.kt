package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

/**
 * Binary media container encoder producing spec-compliant RIFF WAV PCM containers and failing
 * fast with [UnsupportedBackendCapabilityException] for codecs/containers without a native encoder.
 */
object MediaStreamRecorderEncoder {

    data class WebmBlock(
        val trackNumber: Int,
        val relativeTimestampMs: Int,
        val payload: ByteArray,
        val keyframe: Boolean = true
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is WebmBlock) return false
            return trackNumber == other.trackNumber &&
                relativeTimestampMs == other.relativeTimestampMs &&
                keyframe == other.keyframe &&
                payload.contentEquals(other.payload)
        }

        override fun hashCode(): Int {
            var result = trackNumber
            result = 31 * result + relativeTimestampMs
            result = 31 * result + payload.contentHashCode()
            result = 31 * result + keyframe.hashCode()
            return result
        }
    }

    private val SUPPORTED_BASE_MIME_TYPES: Set<String> = setOf(
        "audio/wav",
        "audio/wave",
        "audio/x-wav",
        "audio/pcm",
        "audio/l16"
    )

    private val SUPPORTED_CODECS: Set<String> = setOf(
        "pcm",
        "lpcm"
    )

    /**
     * Returns `true` if [mimeType] (with optional `;codecs=...` parameter) is backed by a real
     * encoder (`audio/wav`, `audio/wave`, `audio/x-wav`, `audio/pcm`, `audio/l16`, or empty string
     * for default PCM WAV selection).
     */
    fun isMimeTypeSupported(mimeType: String): Boolean {
        val trimmed = mimeType.trim().lowercase()
        if (trimmed.isEmpty()) return true
        val parts = trimmed.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        val base = parts.firstOrNull() ?: return false
        if (base !in SUPPORTED_BASE_MIME_TYPES) return false
        for (i in 1 until parts.size) {
            val param = parts[i]
            if (param.startsWith("codecs=")) {
                val rawCodecs = param.removePrefix("codecs=").trim('"', '\'', ' ')
                if (rawCodecs.isEmpty()) return false
                val codecTokens = rawCodecs.split(',').map { it.trim() }
                if (codecTokens.any { it.isEmpty() || it !in SUPPORTED_CODECS }) {
                    return false
                }
            }
        }
        return true
    }

    /**
     * Resolves an explicit or empty MIME type to a concrete canonical MIME type for the track mix,
     * throwing [UnsupportedBackendCapabilityException] when no real codec encoder is available.
     */
    fun resolveMimeType(
        hasAudio: Boolean,
        hasVideo: Boolean,
        requestedMimeType: String = ""
    ): String {
        val trimmed = requestedMimeType.trim()
        if (trimmed.isNotEmpty()) {
            if (!isMimeTypeSupported(trimmed)) {
                throw UnsupportedBackendCapabilityException(
                    capability = "media.recorder.codec",
                    backendName = "MediaStreamRecorderEncoder",
                    message = "Unsupported or unavailable MediaRecorder mimeType '$requestedMimeType': real Opus/Vorbis/VP8/VP9 encoders are unavailable."
                )
            }
            if (hasVideo) {
                throw UnsupportedBackendCapabilityException(
                    capability = "media.recorder.videoCodec",
                    backendName = "MediaStreamRecorderEncoder",
                    message = "Cannot record video tracks into '$trimmed' without a real video codec encoder."
                )
            }
            return trimmed
        }
        if (hasVideo) {
            throw UnsupportedBackendCapabilityException(
                capability = "media.recorder.videoCodec",
                backendName = "MediaStreamRecorderEncoder",
                message = "Video track encoding requires a real VP8/VP9/H264 codec encoder (unavailable)."
            )
        }
        return "audio/wav;codecs=pcm"
    }

    fun isWavMimeType(mimeType: String): Boolean {
        val base = mimeType.trim().lowercase().substringBefore(';').trim()
        return base == "audio/wav" ||
            base == "audio/wave" ||
            base == "audio/x-wav" ||
            base == "audio/pcm" ||
            base == "audio/l16"
    }

    /**
     * Encodes 16-bit signed PCM [samples] into a complete little-endian RIFF WAVE container.
     */
    fun encodeWav(
        samples: ShortArray,
        sampleRate: Int = 44100,
        channels: Int = 1
    ): ByteArray {
        val safeRate = sampleRate.coerceIn(8000, 192_000)
        val safeChannels = channels.coerceIn(1, 8)
        val pcmBytes = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val s = samples[i].toInt()
            pcmBytes[i * 2] = (s and 0xFF).toByte()
            pcmBytes[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        return encodeWavFromPcmBytes(pcmBytes, safeRate, safeChannels)
    }

    /**
     * Encodes raw little-endian 16-bit PCM bytes into a complete RIFF WAVE container.
     */
    fun encodeWavFromPcmBytes(
        pcmLe16: ByteArray,
        sampleRate: Int = 44100,
        channels: Int = 1
    ): ByteArray {
        val header = encodeWavHeader(pcmLe16.size, sampleRate, channels)
        val out = ByteArray(header.size + pcmLe16.size)
        header.copyInto(out, 0)
        pcmLe16.copyInto(out, header.size)
        return out
    }

    /**
     * Produces the 44-byte RIFF/WAVE PCM header for [pcmDataBytesCount] payload bytes.
     */
    fun encodeWavHeader(
        pcmDataBytesCount: Int,
        sampleRate: Int = 44100,
        channels: Int = 1
    ): ByteArray {
        val safeRate = sampleRate.coerceIn(8000, 192_000)
        val safeChannels = channels.coerceIn(1, 8)
        val safeDataSize = pcmDataBytesCount.coerceAtLeast(0)
        val bitsPerSample = 16
        val byteRate = safeRate * safeChannels * (bitsPerSample / 8)
        val blockAlign = safeChannels * (bitsPerSample / 8)
        val riffChunkSize = 36 + safeDataSize

        val header = ByteArray(44)
        // "RIFF"
        header[0] = 'R'.code.toByte()
        header[1] = 'I'.code.toByte()
        header[2] = 'F'.code.toByte()
        header[3] = 'F'.code.toByte()
        writeInt32Le(header, 4, riffChunkSize)
        // "WAVE"
        header[8] = 'W'.code.toByte()
        header[9] = 'A'.code.toByte()
        header[10] = 'V'.code.toByte()
        header[11] = 'E'.code.toByte()
        // "fmt "
        header[12] = 'f'.code.toByte()
        header[13] = 'm'.code.toByte()
        header[14] = 't'.code.toByte()
        header[15] = ' '.code.toByte()
        writeInt32Le(header, 16, 16) // PCM subchunk size
        writeInt16Le(header, 20, 1) // AudioFormat = 1 (PCM)
        writeInt16Le(header, 22, safeChannels)
        writeInt32Le(header, 24, safeRate)
        writeInt32Le(header, 28, byteRate)
        writeInt16Le(header, 32, blockAlign)
        writeInt16Le(header, 34, bitsPerSample)
        // "data"
        header[36] = 'd'.code.toByte()
        header[37] = 'a'.code.toByte()
        header[38] = 't'.code.toByte()
        header[39] = 'a'.code.toByte()
        writeInt32Le(header, 40, safeDataSize)
        return header
    }

    fun encodeWebm(
        frames: List<CapturedMediaFrame>,
        mimeType: String = "video/webm;codecs=vp8,opus",
        hasAudioTrack: Boolean = frames.any { it.kind == CapturedTrackKind.AUDIO },
        hasVideoTrack: Boolean = frames.any { it.kind == CapturedTrackKind.VIDEO },
        fallbackSampleRate: Int = 48000,
        fallbackChannels: Int = 1,
        fallbackWidth: Int = 640,
        fallbackHeight: Int = 480
    ): ByteArray {
        throw UnsupportedBackendCapabilityException(
            capability = "media.recorder.webm",
            backendName = "MediaStreamRecorderEncoder",
            message = "Real Opus/Vorbis/VP8/VP9 codec encoder for '$mimeType' is unavailable."
        )
    }

    fun encodeWebmDocument(
        hasVideo: Boolean,
        hasAudio: Boolean,
        width: Int = 640,
        height: Int = 480,
        sampleRate: Int = 48000,
        channels: Int = 1,
        videoCodec: String = "V_VP8",
        audioCodec: String = "A_OPUS",
        durationMs: Double = 0.0,
        clustersBytes: ByteArray = ByteArray(0)
    ): ByteArray {
        throw UnsupportedBackendCapabilityException(
            capability = "media.recorder.webm",
            backendName = "MediaStreamRecorderEncoder",
            message = "Real Opus/Vorbis/VP8/VP9 codec encoder ($videoCodec/$audioCodec) is unavailable."
        )
    }

    fun encodeWebmCluster(
        clusterTimestampMs: Long,
        blocks: List<WebmBlock>
    ): ByteArray {
        throw UnsupportedBackendCapabilityException(
            capability = "media.recorder.webm",
            backendName = "MediaStreamRecorderEncoder",
            message = "Real WebM cluster encoding is unavailable without an active codec encoder."
        )
    }

    private fun writeInt32Le(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        target[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        target[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun writeInt16Le(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }
}
