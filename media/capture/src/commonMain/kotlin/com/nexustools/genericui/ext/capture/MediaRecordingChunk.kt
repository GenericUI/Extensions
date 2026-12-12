package com.nexustools.genericui.ext.capture

/**
 * Encoded binary media chunk emitted by [MediaRecordingSession] during recording or on stop.
 */
data class MediaRecordingChunk(
    val data: ByteArray,
    val mimeType: String,
    val timestampMs: Long,
    val sequenceIndex: Int,
    val isFinal: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MediaRecordingChunk) return false
        if (!data.contentEquals(other.data)) return false
        if (mimeType != other.mimeType) return false
        if (timestampMs != other.timestampMs) return false
        if (sequenceIndex != other.sequenceIndex) return false
        if (isFinal != other.isFinal) return false
        return true
    }

    override fun hashCode(): Int {
        var result = data.contentHashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + timestampMs.hashCode()
        result = 31 * result + sequenceIndex
        result = 31 * result + isFinal.hashCode()
        return result
    }
}
