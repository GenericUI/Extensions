@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.media.audio

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.value
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioFormat
import platform.AVFAudio.AVAudioPCMFormatFloat32
import platform.AVFAudio.AVAudioSourceNode
import platform.Foundation.NSError
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException

private val catchLogger = NullLogger("genericui:media:audio")

/**
 * Apple (`macosMain` & `iosMain`) [AudioOutputStream] backed by `AVAudioEngine` and
 * `AVAudioSourceNode` pulling lock-free PCM float frames on the CoreAudio render thread.
 */
internal class AppleAudioOutputStream(
    override val config: AudioOutputConfig
) : AudioOutputStream {

    private val stateLock = KNodePlatformLock()
    private val ring = SpscAudioRingBuffer(config.bufferFrames * 4, config.channels)
    private val running = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val scratchFrames = maxOf(config.bufferFrames * 4, 4096)
    private val renderScratch = FloatArray(scratchFrames * config.channels)
    private var activeEngine: AVAudioEngine? = null
    private var activeSourceNode: AVAudioSourceNode? = null

    override val isRunning: Boolean
        get() = running.load()

    override val underrunCount: Long
        get() = ring.underrunCount

    override fun start() {
        stateLock.withLock {
            check(!closed.load()) { "AudioOutputStream is closed." }
            if (running.load()) return

            try {
                activateAppleAudioOutputSession()
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                catchLogger.debug("AVAudioSession activation warning: ${t.message ?: t}")
            }

            val format = AVAudioFormat(
                commonFormat = AVAudioPCMFormatFloat32,
                sampleRate = config.sampleRate.toDouble(),
                channels = config.channels.toUInt(),
                interleaved = false
            )
            if (format.channelCount == 0u) {
                throw UnsupportedBackendCapabilityException(
                    capability = "audio.output",
                    backendName = "Apple",
                    message = "AVAudioFormat could not represent $config."
                )
            }

            val engine = AVAudioEngine()
            val channels = config.channels
            val sourceNode = AVAudioSourceNode(format = format, renderBlock = { isSilence, _, frameCount, outputData ->
                val abl = outputData?.pointed ?: return@AVAudioSourceNode 0
                val framesToRender = frameCount.toInt()
                if (framesToRender <= 0) {
                    isSilence?.pointed?.value = true
                    return@AVAudioSourceNode 0
                }
                val numBuffers = abl.mNumberBuffers.toInt()
                var rendered = 0
                var totalReadFromRing = 0
                while (rendered < framesToRender) {
                    val chunk = minOf(framesToRender - rendered, scratchFrames)
                    totalReadFromRing += ring.readFrames(renderScratch, 0, chunk, zeroFillOnUnderrun = true)
                    if (numBuffers == 1 && channels > 1) {
                        val ptr = abl.mBuffers[0].mData?.reinterpret<FloatVar>()
                        if (ptr != null) {
                            val baseSample = rendered * channels
                            val count = chunk * channels
                            for (s in 0 until count) {
                                ptr[baseSample + s] = renderScratch[s]
                            }
                        }
                    } else {
                        for (bufIdx in 0 until numBuffers) {
                            val ptr = abl.mBuffers[bufIdx].mData?.reinterpret<FloatVar>() ?: continue
                            if (bufIdx < channels) {
                                for (f in 0 until chunk) {
                                    ptr[rendered + f] = renderScratch[f * channels + bufIdx]
                                }
                            } else {
                                for (f in 0 until chunk) {
                                    ptr[rendered + f] = 0.0f
                                }
                            }
                        }
                    }
                    rendered += chunk
                }
                isSilence?.pointed?.value = (totalReadFromRing == 0)
                0
            })

            engine.attachNode(sourceNode)
            engine.connect(sourceNode, to = engine.mainMixerNode, format = format)
            engine.prepare()

            val startErr = memScoped {
                val errVar = alloc<ObjCObjectVar<NSError?>>()
                errVar.value = null
                val ok = engine.startAndReturnError(errVar.ptr)
                if (ok) null else (errVar.value?.localizedDescription ?: "AVAudioEngine failed to start.")
            }
            if (startErr != null) {
                try {
                    engine.disconnectNodeOutput(sourceNode)
                    engine.detachNode(sourceNode)
                    engine.stop()
                } catch (cleanupErr: Throwable) {
                    if (cleanupErr is Error) throw cleanupErr
                    catchLogger.debug("Recovered AVAudioEngine cleanup error: ${cleanupErr.message ?: cleanupErr}")
                }
                throw UnsupportedBackendCapabilityException(
                    capability = "audio.output",
                    backendName = "Apple",
                    message = startErr
                )
            }

            activeEngine = engine
            activeSourceNode = sourceNode
            running.store(true)
        }
    }

    override fun writeFloatPcm(samples: FloatArray, offset: Int, frameCount: Int): Int {
        check(!closed.load()) { "AudioOutputStream is closed." }
        return ring.writeFrames(samples, offset, frameCount)
    }

    override fun bufferedFrames(): Int = ring.bufferedFrames()

    override fun stop() {
        val (engine, node) = stateLock.withLock {
            if (!running.exchange(false)) {
                ring.reset()
                return
            }
            val pair = activeEngine to activeSourceNode
            activeEngine = null
            activeSourceNode = null
            pair
        }
        if (engine != null) {
            try {
                engine.stop()
            } catch (t: Throwable) {
                if (t is Error) throw t
                catchLogger.debug("Recovered AVAudioEngine stop error: ${t.message ?: t}")
            }
            if (node != null) {
                try {
                    engine.disconnectNodeOutput(node)
                    engine.detachNode(node)
                } catch (t: Throwable) {
                    if (t is Error) throw t
                    catchLogger.debug("Recovered AVAudioEngine detach error: ${t.message ?: t}")
                }
            }
            try {
                engine.reset()
            } catch (t: Throwable) {
                if (t is Error) throw t
                catchLogger.debug("Recovered AVAudioEngine reset error: ${t.message ?: t}")
            }
        }
        ring.reset()
    }

    override fun close() {
        if (closed.exchange(true)) return
        stop()
    }
}
