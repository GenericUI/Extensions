@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.media.audio

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.knode.nulllogger.NullLogger
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt

private val catchLogger = NullLogger("genericui:media:audio")
private val nextWebStreamId = AtomicInt(1)

/**
 * Web (`jsMain` & `wasmJsMain`) [AudioOutputStream] backed by Web Audio `AudioContext` and an
 * inline Blob-URL `AudioWorkletNode` pulling PCM frames from a `Float32Array` ring buffer.
 */
internal class WebAudioOutputStream(
    override val config: AudioOutputConfig
) : AudioOutputStream {

    internal val streamId: Int = nextWebStreamId.fetchAndAdd(1)
    private val workletCapacityFrames: Int = config.bufferFrames * 4
    private val ring = SpscAudioRingBuffer(workletCapacityFrames, config.channels)
    private val running = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val pumpScratch = FloatArray(workletCapacityFrames * config.channels)
    private var workletBufferedFrames: Int = 0
    private var workletUnderruns: Long = 0L

    override val isRunning: Boolean
        get() = running.load()

    override val underrunCount: Long
        get() = ring.underrunCount + workletUnderruns

    override fun start() {
        check(!closed.load()) { "AudioOutputStream is closed." }
        if (running.load()) return
        if (!WebAudioOutputInterop.isAudioWorkletOutputSupported()) {
            throw UnsupportedBackendCapabilityException(
                capability = "audio.output",
                backendName = "Web",
                message = "Web Audio AudioContext / AudioWorkletNode is unavailable in this environment."
            )
        }
        running.store(true)
        workletBufferedFrames = 0
        WebAudioOutputInterop.startStream(
            streamId = streamId,
            sampleRate = config.sampleRate,
            channels = config.channels,
            workletCapacityFrames = workletCapacityFrames,
            onNeedData = {
                pumpToWorklet()
            },
            onStats = { consumed, totalUnderruns ->
                workletBufferedFrames = (workletBufferedFrames - consumed).coerceAtLeast(0)
                if (totalUnderruns.toLong() > workletUnderruns) {
                    workletUnderruns = totalUnderruns.toLong()
                }
            },
            onError = { errMsg ->
                catchLogger.debug("Web AudioWorklet stream #$streamId error: $errMsg")
            }
        )
    }

    override fun writeFloatPcm(samples: FloatArray, offset: Int, frameCount: Int): Int {
        check(!closed.load()) { "AudioOutputStream is closed." }
        val written = ring.writeFrames(samples, offset, frameCount)
        if (running.load()) {
            pumpToWorklet()
        }
        return written
    }

    private fun pumpToWorklet() {
        if (!running.load()) return
        val freeWorklet = (workletCapacityFrames - workletBufferedFrames).coerceAtLeast(0)
        val availRing = ring.bufferedFrames()
        val toSend = minOf(freeWorklet, availRing)
        if (toSend <= 0) return
        val read = ring.readFrames(pumpScratch, 0, toSend, zeroFillOnUnderrun = false)
        if (read > 0) {
            if (WebAudioOutputInterop.postFloatPcm(streamId, pumpScratch, read * config.channels)) {
                workletBufferedFrames += read
            }
        }
    }

    override fun bufferedFrames(): Int =
        ring.bufferedFrames() + workletBufferedFrames.coerceAtLeast(0)

    override fun stop() {
        if (!running.exchange(false)) {
            ring.reset()
            workletBufferedFrames = 0
            return
        }
        WebAudioOutputInterop.stopStream(streamId)
        workletBufferedFrames = 0
        ring.reset()
    }

    override fun close() {
        if (closed.exchange(true)) return
        stop()
    }
}
