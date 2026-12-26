@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.capture

import com.nexustools.knode.nulllogger.NullLogger
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.AVFAudio.AVAudioEngine
import platform.Foundation.NSError
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.TimeSource

private val catchLogger = NullLogger("genericui:capture")

/**
 * Shared Apple (`macosMain` & `iosMain`) microphone tap powered by `AVAudioEngine`
 * `inputNode.installTapOnBus(...)`, converting CoreAudio PCM buffers to interleaved PCM16 frames.
 */
internal class AppleAudioCaptureTap private constructor(
    private val audioEngine: AVAudioEngine
) {
    private val stopped = AtomicBoolean(false)

    fun stop() {
        if (stopped.exchange(true)) return
        try {
            audioEngine.stop()
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            catchLogger.debug("Recovered AVAudioEngine stop error: ${t.message ?: t}")
        }
        try {
            audioEngine.inputNode.removeTapOnBus(0u)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            catchLogger.debug("Recovered AVAudioEngine removeTapOnBus error: ${t.message ?: t}")
        }
        try {
            audioEngine.reset()
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            catchLogger.debug("Recovered AVAudioEngine reset error: ${t.message ?: t}")
        }
    }

    internal companion object {
        fun start(
            trackId: String,
            targetSampleRate: Int,
            targetChannels: Int,
            startMark: TimeSource.Monotonic.ValueTimeMark,
            onFrame: (CapturedMediaFrame) -> Unit
        ): AppleAudioCaptureTap {
            try {
                activateAppleAudioCaptureSession()
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                catchLogger.debug("AVAudioSession activation warning: ${t.message ?: t}")
            }

            val engine = AVAudioEngine()
            val inputNode = engine.inputNode
            val hwFormat = inputNode.outputFormatForBus(0u)
            val hwChannels = hwFormat.channelCount.toInt()
            val hwSampleRate = hwFormat.sampleRate.toInt()
            if (hwChannels <= 0 || hwSampleRate <= 0) {
                throw MediaCaptureException.notReadable(
                    "AVAudioEngine inputNode reported invalid format (${hwChannels}ch @ ${hwSampleRate}Hz)."
                )
            }

            val tapBufferFrames = (hwSampleRate / 50).coerceIn(256, 2048).toUInt()
            inputNode.installTapOnBus(0u, tapBufferFrames, hwFormat) { buffer, _ ->
                val pcmBuf = buffer ?: return@installTapOnBus
                val frameCount = pcmBuf.frameLength.toInt()
                if (frameCount <= 0) return@installTapOnBus
                val fmt = pcmBuf.format
                val bufChannels = fmt.channelCount.toInt().coerceAtLeast(1)
                val bufRate = fmt.sampleRate.toInt().coerceAtLeast(8000)
                val floatPtrs = pcmBuf.floatChannelData
                val int16Ptrs = pcmBuf.int16ChannelData

                val pcm16 = if (floatPtrs != null) {
                    if (fmt.interleaved) {
                        val ptr = floatPtrs[0] ?: return@installTapOnBus
                        val interleaved = FloatArray(frameCount * bufChannels) { idx -> ptr[idx] }
                        Pcm16FrameConverter.floatInterleavedToPcm16(
                            samples = interleaved,
                            frameCount = frameCount,
                            srcChannels = bufChannels,
                            dstChannels = targetChannels,
                            srcSampleRate = bufRate,
                            dstSampleRate = targetSampleRate
                        )
                    } else {
                        val planar = Array(bufChannels) { ch ->
                            val chPtr = floatPtrs[ch]
                            if (chPtr != null) FloatArray(frameCount) { f -> chPtr[f] } else FloatArray(frameCount)
                        }
                        Pcm16FrameConverter.floatPlanarToPcm16(
                            channelsData = planar,
                            frameCount = frameCount,
                            dstChannels = targetChannels,
                            srcSampleRate = bufRate,
                            dstSampleRate = targetSampleRate
                        )
                    }
                } else if (int16Ptrs != null) {
                    val planar = Array(bufChannels) { ch ->
                        val chPtr = int16Ptrs[ch]
                        if (chPtr != null) {
                            FloatArray(frameCount) { f -> chPtr[f].toFloat() / 32768.0f }
                        } else {
                            FloatArray(frameCount)
                        }
                    }
                    Pcm16FrameConverter.floatPlanarToPcm16(
                        channelsData = planar,
                        frameCount = frameCount,
                        dstChannels = targetChannels,
                        srcSampleRate = bufRate,
                        dstSampleRate = targetSampleRate
                    )
                } else {
                    return@installTapOnBus
                }

                if (pcm16.isNotEmpty()) {
                    onFrame(
                        CapturedMediaFrame(
                            trackId = trackId,
                            kind = CapturedTrackKind.AUDIO,
                            timestampUs = startMark.elapsedNow().inWholeMicroseconds,
                            pcm16Samples = pcm16,
                            sampleRate = targetSampleRate,
                            channelCount = targetChannels
                        )
                    )
                }
            }

            engine.prepare()
            val startError = memScoped {
                val errVar = alloc<ObjCObjectVar<NSError?>>()
                errVar.value = null
                val ok = engine.startAndReturnError(errVar.ptr)
                if (ok) null else (errVar.value?.localizedDescription ?: "AVAudioEngine failed to start audio capture.")
            }
            if (startError != null) {
                try {
                    inputNode.removeTapOnBus(0u)
                } catch (t: Throwable) {
                    if (t is Error) throw t
                    catchLogger.debug("Recovered AVAudioEngine tap cleanup error: ${t.message ?: t}")
                }
                try {
                    engine.stop()
                } catch (t: Throwable) {
                    if (t is Error) throw t
                    catchLogger.debug("Recovered AVAudioEngine stop error: ${t.message ?: t}")
                }
                throw MediaCaptureException.notReadable(startError)
            }

            return AppleAudioCaptureTap(engine)
        }
    }
}
