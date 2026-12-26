@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.media.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException

private val catchLogger = NullLogger("genericui:media:audio")

/**
 * Android [AudioOutputStream] backed by `android.media.AudioTrack` in
 * `ENCODING_PCM_FLOAT` + `PERFORMANCE_MODE_LOW_LATENCY` (API 26+).
 */
internal class AndroidAudioOutputStream(
    override val config: AudioOutputConfig
) : AudioOutputStream {

    private val stateLock = KNodePlatformLock()
    private val ring = SpscAudioRingBuffer(config.bufferFrames * 4, config.channels)
    private val running = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private var activeTrack: AudioTrack? = null
    private var feederThread: Thread? = null

    override val isRunning: Boolean
        get() = running.load()

    override val underrunCount: Long
        get() = ring.underrunCount

    override fun start() {
        stateLock.withLock {
            check(!closed.load()) { "AudioOutputStream is closed." }
            if (running.load()) return
            val channelMask = resolveChannelMask(config.channels)
            val minBufferBytes = try {
                AudioTrack.getMinBufferSize(
                    config.sampleRate,
                    channelMask,
                    AudioFormat.ENCODING_PCM_FLOAT
                )
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                throw UnsupportedBackendCapabilityException(
                    capability = "audio.output",
                    backendName = "Android",
                    message = "AudioTrack.getMinBufferSize failed: ${t.message}",
                    cause = t
                )
            }
            if (minBufferBytes <= 0) {
                throw UnsupportedBackendCapabilityException(
                    capability = "audio.output",
                    backendName = "Android",
                    message = "AudioTrack.getMinBufferSize returned $minBufferBytes for $config."
                )
            }
            val desiredBytes = config.bufferFrames * config.channels * 4 * 2
            val bufferSizeInBytes = maxOf(minBufferBytes, desiredBytes)

            val track = try {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val fmt = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(config.sampleRate)
                    .setChannelMask(channelMask)
                    .build()
                val builder = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(bufferSizeInBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                }
                builder.build()
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                throw UnsupportedBackendCapabilityException(
                    capability = "audio.output",
                    backendName = "Android",
                    message = "Failed to build Android AudioTrack: ${t.message}",
                    cause = t
                )
            }

            if (track.state != AudioTrack.STATE_INITIALIZED) {
                try {
                    track.release()
                } catch (releaseErr: Throwable) {
                    if (releaseErr is Error) throw releaseErr
                    catchLogger.debug("Recovered AudioTrack release error: ${releaseErr.message ?: releaseErr}")
                }
                throw UnsupportedBackendCapabilityException(
                    capability = "audio.output",
                    backendName = "Android",
                    message = "Android AudioTrack failed to initialize (state=${track.state})."
                )
            }

            try {
                track.play()
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                try {
                    track.release()
                } catch (releaseErr: Throwable) {
                    if (releaseErr is Error) throw releaseErr
                    catchLogger.debug("Recovered AudioTrack release error: ${releaseErr.message ?: releaseErr}")
                }
                throw UnsupportedBackendCapabilityException(
                    capability = "audio.output",
                    backendName = "Android",
                    message = "Android AudioTrack.play() failed: ${t.message}",
                    cause = t
                )
            }

            activeTrack = track
            running.store(true)
            val thread = Thread({
                feederLoop(track)
            }, "GenericUI-AndroidAudioOutput").apply {
                isDaemon = true
                priority = Thread.MAX_PRIORITY
                start()
            }
            feederThread = thread
        }
    }

    private fun feederLoop(track: AudioTrack) {
        val frameCount = config.bufferFrames
        val sampleCount = frameCount * config.channels
        val floatScratch = FloatArray(sampleCount)
        var lastUnderruns = 0
        while (running.load()) {
            ring.readFrames(floatScratch, 0, frameCount, zeroFillOnUnderrun = true)
            if (!running.load()) break
            val written = try {
                track.write(floatScratch, 0, sampleCount, AudioTrack.WRITE_BLOCKING)
            } catch (t: Throwable) {
                if (t is Error) throw t
                if (running.load()) {
                    catchLogger.debug("Android AudioTrack.write terminated: ${t.message ?: t}")
                }
                break
            }
            if (written < 0) break
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val hwUnderruns = try {
                    track.underrunCount
                } catch (t: Throwable) {
                    if (t is Error) throw t
                    lastUnderruns
                }
                if (hwUnderruns > lastUnderruns) {
                    val delta = hwUnderruns - lastUnderruns
                    lastUnderruns = hwUnderruns
                    for (i in 0 until delta) ring.recordUnderrun()
                }
            }
        }
    }

    override fun writeFloatPcm(samples: FloatArray, offset: Int, frameCount: Int): Int {
        check(!closed.load()) { "AudioOutputStream is closed." }
        return ring.writeFrames(samples, offset, frameCount)
    }

    override fun bufferedFrames(): Int = ring.bufferedFrames()

    override fun stop() {
        var trackToRelease: AudioTrack? = null
        var threadToJoin: Thread? = null
        stateLock.withLock {
            if (!running.exchange(false)) {
                ring.reset()
                return
            }
            trackToRelease = activeTrack
            activeTrack = null
            threadToJoin = feederThread
            feederThread = null
        }
        trackToRelease?.let { track ->
            try {
                track.pause()
            } catch (t: Throwable) {
                if (t is Error) throw t
                catchLogger.debug("Recovered AudioTrack pause error: ${t.message ?: t}")
            }
            try {
                track.flush()
            } catch (t: Throwable) {
                if (t is Error) throw t
                catchLogger.debug("Recovered AudioTrack flush error: ${t.message ?: t}")
            }
            try {
                track.stop()
            } catch (t: Throwable) {
                if (t is Error) throw t
                catchLogger.debug("Recovered AudioTrack stop error: ${t.message ?: t}")
            }
        }
        threadToJoin?.join(500)
        trackToRelease?.let { track ->
            try {
                track.release()
            } catch (t: Throwable) {
                if (t is Error) throw t
                catchLogger.debug("Recovered AudioTrack release error: ${t.message ?: t}")
            }
        }
        ring.reset()
    }

    override fun close() {
        if (closed.exchange(true)) return
        stop()
    }

    internal companion object {
        fun resolveChannelMask(channels: Int): Int = when (channels) {
            1 -> AudioFormat.CHANNEL_OUT_MONO
            2 -> AudioFormat.CHANNEL_OUT_STEREO
            4 -> AudioFormat.CHANNEL_OUT_QUAD
            6 -> AudioFormat.CHANNEL_OUT_5POINT1
            8 -> AudioFormat.CHANNEL_OUT_7POINT1_SURROUND
            else -> throw UnsupportedBackendCapabilityException(
                capability = "audio.output",
                backendName = "Android",
                message = "Unsupported Android AudioTrack channel count: $channels."
            )
        }

        fun isSupported(): Boolean {
            return try {
                AudioTrack.getMinBufferSize(
                    48_000,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_FLOAT
                ) > 0
            } catch (t: Throwable) {
                if (t is Error) throw t
                catchLogger.debug("Android AudioTrack support probe failed: ${t.message ?: t}")
                false
            }
        }
    }
}
