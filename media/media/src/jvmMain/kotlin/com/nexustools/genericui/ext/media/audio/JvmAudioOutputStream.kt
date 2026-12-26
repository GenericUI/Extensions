@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.media.audio

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine

private val catchLogger = NullLogger("genericui:media:audio")

/**
 * JVM desktop [AudioOutputStream] feeding 16-bit little-endian PCM to a
 * [javax.sound.sampled.SourceDataLine] from a dedicated daemon feeder thread.
 */
internal class JvmAudioOutputStream(
    override val config: AudioOutputConfig
) : AudioOutputStream {

    private val stateLock = KNodePlatformLock()
    private val ring = SpscAudioRingBuffer(config.bufferFrames * 4, config.channels)
    private val running = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private var activeLine: SourceDataLine? = null
    private var feederThread: Thread? = null

    override val isRunning: Boolean
        get() = running.load()

    override val underrunCount: Long
        get() = ring.underrunCount

    override fun start() {
        stateLock.withLock {
            check(!closed.load()) { "AudioOutputStream is closed." }
            if (running.load()) return
            val format = AudioFormat(config.sampleRate.toFloat(), 16, config.channels, true, false)
            val info = DataLine.Info(SourceDataLine::class.java, format)
            val line = try {
                if (!AudioSystem.isLineSupported(info)) {
                    throw UnsupportedBackendCapabilityException(
                        capability = "audio.output",
                        backendName = "JVM",
                        message = "No JVM SourceDataLine supports $format."
                    )
                }
                (AudioSystem.getLine(info) as? SourceDataLine)
                    ?: throw UnsupportedBackendCapabilityException(
                        capability = "audio.output",
                        backendName = "JVM",
                        message = "AudioSystem returned a non-SourceDataLine for $format."
                    )
            } catch (e: UnsupportedBackendCapabilityException) {
                throw e
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                throw UnsupportedBackendCapabilityException(
                    capability = "audio.output",
                    backendName = "JVM",
                    message = "Failed to acquire JVM SourceDataLine: ${t.message}",
                    cause = t
                )
            }
            try {
                val hardwareBufferBytes = config.bufferFrames * config.channels * 2 * 2
                line.open(format, hardwareBufferBytes)
                line.start()
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                try {
                    line.close()
                } catch (closeErr: Throwable) {
                    if (closeErr is Error) throw closeErr
                    catchLogger.debug("Recovered SourceDataLine close error: ${closeErr.message ?: closeErr}")
                }
                throw UnsupportedBackendCapabilityException(
                    capability = "audio.output",
                    backendName = "JVM",
                    message = "Failed to open/start JVM SourceDataLine: ${t.message}",
                    cause = t
                )
            }

            activeLine = line
            running.store(true)
            val thread = Thread({
                feederLoop(line)
            }, "GenericUI-JvmAudioOutput").apply {
                isDaemon = true
                priority = Thread.MAX_PRIORITY
                start()
            }
            feederThread = thread
        }
    }

    private fun feederLoop(line: SourceDataLine) {
        val frameCount = config.bufferFrames
        val sampleCount = frameCount * config.channels
        val floatScratch = FloatArray(sampleCount)
        val pcmBytes = ByteArray(sampleCount * 2)
        while (running.load()) {
            ring.readS16LeFrames(floatScratch, pcmBytes, frameCount)
            if (!running.load()) break
            try {
                val written = line.write(pcmBytes, 0, pcmBytes.size)
                if (written < pcmBytes.size && running.load()) {
                    ring.recordUnderrun()
                }
            } catch (t: Throwable) {
                if (t is Error) throw t
                if (running.load()) {
                    catchLogger.debug("JVM SourceDataLine write terminated: ${t.message ?: t}")
                }
                break
            }
        }
    }

    override fun writeFloatPcm(samples: FloatArray, offset: Int, frameCount: Int): Int {
        check(!closed.load()) { "AudioOutputStream is closed." }
        return ring.writeFrames(samples, offset, frameCount)
    }

    override fun bufferedFrames(): Int = ring.bufferedFrames()

    override fun stop() {
        var lineToClose: SourceDataLine? = null
        var threadToJoin: Thread? = null
        stateLock.withLock {
            if (!running.exchange(false)) {
                ring.reset()
                return
            }
            lineToClose = activeLine
            activeLine = null
            threadToJoin = feederThread
            feederThread = null
        }
        lineToClose?.let { line ->
            try {
                line.stop()
            } catch (t: Throwable) {
                if (t is Error) throw t
                catchLogger.debug("Recovered SourceDataLine stop error: ${t.message ?: t}")
            }
            try {
                line.flush()
            } catch (t: Throwable) {
                if (t is Error) throw t
                catchLogger.debug("Recovered SourceDataLine flush error: ${t.message ?: t}")
            }
            try {
                line.close()
            } catch (t: Throwable) {
                if (t is Error) throw t
                catchLogger.debug("Recovered SourceDataLine close error: ${t.message ?: t}")
            }
        }
        threadToJoin?.join(500)
        ring.reset()
    }

    override fun close() {
        if (closed.exchange(true)) return
        stop()
    }

    internal companion object {
        fun isFormatSupported(config: AudioOutputConfig): Boolean {
            return try {
                if (AudioSystem.getMixerInfo().isEmpty()) return false
                val format = AudioFormat(config.sampleRate.toFloat(), 16, config.channels, true, false)
                val info = DataLine.Info(SourceDataLine::class.java, format)
                AudioSystem.isLineSupported(info)
            } catch (t: Throwable) {
                if (t is Error) throw t
                catchLogger.debug("JVM audio probe failed: ${t.message ?: t}")
                false
            }
        }
    }
}
