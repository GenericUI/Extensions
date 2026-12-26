package com.nexustools.genericui.ext.media.audio

/**
 * Configuration parameters for a low-latency [AudioOutputStream].
 */
data class AudioOutputConfig(
    val sampleRate: Int = 48_000,
    val channels: Int = 1,
    val bufferFrames: Int = 512
) {
    init {
        require(sampleRate > 0) { "sampleRate must be positive, got $sampleRate" }
        require(channels > 0) { "channels must be positive, got $channels" }
        require(bufferFrames > 0) { "bufferFrames must be positive, got $bufferFrames" }
        require(bufferFrames.toLong() * channels.toLong() * 4L <= Int.MAX_VALUE.toLong()) {
            "bufferFrames ($bufferFrames) * channels ($channels) exceeds supported capacity"
        }
    }
}
