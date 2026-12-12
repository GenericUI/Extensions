package com.nexustools.genericui.ext.capture

/**
 * Captured audio PCM or video RGBA frame produced by a [CapturedMediaTrack].
 */
data class CapturedMediaFrame(
    val trackId: String,
    val kind: CapturedTrackKind,
    val timestampUs: Long,
    val pcm16Samples: ShortArray? = null,
    val sampleRate: Int = 44100,
    val channelCount: Int = 1,
    val width: Int = 0,
    val height: Int = 0,
    val rgbaBytes: ByteArray? = null
) {
    /**
     * Encodes [pcm16Samples] as little-endian 16-bit signed PCM bytes.
     */
    fun pcmLittleEndianBytes(): ByteArray {
        val samples = pcm16Samples ?: return ByteArray(0)
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val v = samples[i].toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
        }
        return out
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CapturedMediaFrame) return false
        if (trackId != other.trackId) return false
        if (kind != other.kind) return false
        if (timestampUs != other.timestampUs) return false
        if (sampleRate != other.sampleRate) return false
        if (channelCount != other.channelCount) return false
        if (width != other.width) return false
        if (height != other.height) return false
        if (pcm16Samples != null) {
            if (other.pcm16Samples == null || !pcm16Samples.contentEquals(other.pcm16Samples)) return false
        } else if (other.pcm16Samples != null) {
            return false
        }
        if (rgbaBytes != null) {
            if (other.rgbaBytes == null || !rgbaBytes.contentEquals(other.rgbaBytes)) return false
        } else if (other.rgbaBytes != null) {
            return false
        }
        return true
    }

    override fun hashCode(): Int {
        var result = trackId.hashCode()
        result = 31 * result + kind.hashCode()
        result = 31 * result + timestampUs.hashCode()
        result = 31 * result + (pcm16Samples?.contentHashCode() ?: 0)
        result = 31 * result + sampleRate
        result = 31 * result + channelCount
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + (rgbaBytes?.contentHashCode() ?: 0)
        return result
    }
}
