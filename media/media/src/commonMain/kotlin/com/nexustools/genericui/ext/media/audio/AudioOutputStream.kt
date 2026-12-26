package com.nexustools.genericui.ext.media.audio

/**
 * Low-latency streaming PCM audio output interface backed by a lock-free SPSC ring buffer and
 * platform-native audio output hardware.
 */
interface AudioOutputStream : AutoCloseable {
    val config: AudioOutputConfig
    val isRunning: Boolean
    val underrunCount: Long

    fun start()

    fun writeFloatPcm(
        samples: FloatArray,
        offset: Int = 0,
        frameCount: Int = (samples.size - offset) / config.channels
    ): Int

    fun bufferedFrames(): Int

    fun stop()

    override fun close()
}
