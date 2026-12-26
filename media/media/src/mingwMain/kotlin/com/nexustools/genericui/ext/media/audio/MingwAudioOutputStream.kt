@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.media.audio

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toLong
import kotlinx.cinterop.value
import platform.windows.CALLBACK_EVENT
import platform.windows.CloseHandle
import platform.windows.CreateEventA
import platform.windows.CreateThread
import platform.windows.HANDLE
import platform.windows.HWAVEOUT
import platform.windows.HWAVEOUTVar
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.MMSYSERR_NOERROR
import platform.windows.SetEvent
import platform.windows.WAVEFORMATEX
import platform.windows.WAVEHDR
import platform.windows.WAVE_FORMAT_PCM
import platform.windows.WAVE_MAPPER
import platform.windows.WHDR_DONE
import platform.windows.WaitForSingleObject
import platform.windows.waveOutClose
import platform.windows.waveOutGetNumDevs
import platform.windows.waveOutOpen
import platform.windows.waveOutPrepareHeader
import platform.windows.waveOutReset
import platform.windows.waveOutUnprepareHeader
import platform.windows.waveOutWrite
import kotlin.concurrent.atomics.AtomicBoolean

private val catchLogger = NullLogger("genericui:media:audio")

private val mingwAudioFeederEntry = staticCFunction { param: COpaquePointer? ->
    val fn = param?.asStableRef<() -> Unit>()?.let { ref ->
        val action = ref.get()
        ref.dispose()
        action
    }
    fn?.invoke()
    0u
}

/**
 * Windows (`mingwX64`) [AudioOutputStream] backed by WinMM `waveOutOpen` / `waveOutPrepareHeader` /
 * `waveOutWrite` with a double-buffered `WAVEHDR` ring and event-driven feeder thread.
 */
internal class MingwAudioOutputStream(
    override val config: AudioOutputConfig
) : AudioOutputStream {

    private class NativeState(
        val waveOut: HWAVEOUT,
        val eventHandle: HANDLE,
        val headers: Array<WAVEHDR>,
        val buffers: Array<CPointer<ByteVar>>,
        val bufferBytes: Int,
        var threadHandle: HANDLE? = null
    )

    private val stateLock = KNodePlatformLock()
    private val ring = SpscAudioRingBuffer(config.bufferFrames * 4, config.channels)
    private val running = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private var nativeState: NativeState? = null

    override val isRunning: Boolean
        get() = running.load()

    override val underrunCount: Long
        get() = ring.underrunCount

    override fun start() {
        stateLock.withLock {
            check(!closed.load()) { "AudioOutputStream is closed." }
            if (running.load()) return
            if (waveOutGetNumDevs() == 0u) {
                throw UnsupportedBackendCapabilityException(
                    capability = "audio.output",
                    backendName = "Windows",
                    message = "No WinMM waveOut audio output devices were found."
                )
            }

            val eventHandle = CreateEventA(null, 0, 0, null)
                ?: throw UnsupportedBackendCapabilityException(
                    capability = "audio.output",
                    backendName = "Windows",
                    message = "CreateEventA failed while initializing WinMM audio output."
                )

            val hwo: HWAVEOUT = memScoped {
                val hwoVar = alloc<HWAVEOUTVar>()
                val wfx = alloc<WAVEFORMATEX>()
                val blockAlign = config.channels * 2
                wfx.wFormatTag = WAVE_FORMAT_PCM.toUShort()
                wfx.nChannels = config.channels.toUShort()
                wfx.nSamplesPerSec = config.sampleRate.toUInt()
                wfx.wBitsPerSample = 16u
                wfx.nBlockAlign = blockAlign.toUShort()
                wfx.nAvgBytesPerSec = (config.sampleRate * blockAlign).toUInt()
                wfx.cbSize = 0u

                val openRc = waveOutOpen(
                    hwoVar.ptr,
                    WAVE_MAPPER,
                    wfx.ptr,
                    eventHandle.toLong().toULong(),
                    0uL,
                    CALLBACK_EVENT.toUInt()
                )
                val opened = hwoVar.value
                if (openRc != MMSYSERR_NOERROR.toUInt() || opened == null) {
                    CloseHandle(eventHandle)
                    throw UnsupportedBackendCapabilityException(
                        capability = "audio.output",
                        backendName = "Windows",
                        message = "WinMM waveOutOpen failed for $config (error=$openRc)."
                    )
                }
                opened
            }

            val bufferBytes = config.bufferFrames * config.channels * 2
            val hdrSize = sizeOf<WAVEHDR>().toUInt()
            val headers = Array(BUFFER_COUNT) { nativeHeap.alloc<WAVEHDR>() }
            val buffers = Array(BUFFER_COUNT) { nativeHeap.allocArray<ByteVar>(bufferBytes) }

            val floatScratch = FloatArray(config.bufferFrames * config.channels)
            val pcmScratch = ByteArray(bufferBytes)

            var preparedCount = 0
            try {
                for (i in 0 until BUFFER_COUNT) {
                    val hdr = headers[i]
                    val buf = buffers[i]
                    hdr.lpData = buf
                    hdr.dwBufferLength = bufferBytes.toUInt()
                    hdr.dwBytesRecorded = 0u
                    hdr.dwUser = 0uL
                    hdr.dwFlags = 0u
                    hdr.dwLoops = 0u
                    hdr.lpNext = null
                    hdr.reserved = 0uL

                    val prepRc = waveOutPrepareHeader(hwo, hdr.ptr, hdrSize)
                    if (prepRc != MMSYSERR_NOERROR.toUInt()) {
                        throw UnsupportedBackendCapabilityException(
                            capability = "audio.output",
                            backendName = "Windows",
                            message = "WinMM waveOutPrepareHeader failed (error=$prepRc)."
                        )
                    }
                    preparedCount++
                }

                val state = NativeState(hwo, eventHandle, headers, buffers, bufferBytes)
                nativeState = state
                running.store(true)

                // Prime both double-buffered WAVEHDR slots before starting the event-driven feeder.
                for (i in 0 until BUFFER_COUNT) {
                    fillAndSubmitHeader(state, i, hdrSize, floatScratch, pcmScratch)
                }

                val ref = StableRef.create { feederLoop(state) }
                val threadHandle = CreateThread(null, 0uL, mingwAudioFeederEntry, ref.asCPointer(), 0u, null)
                if (threadHandle == null || threadHandle == INVALID_HANDLE_VALUE) {
                    ref.dispose()
                    throw UnsupportedBackendCapabilityException(
                        capability = "audio.output",
                        backendName = "Windows",
                        message = "CreateThread failed for WinMM audio feeder."
                    )
                }
                state.threadHandle = threadHandle
            } catch (t: Throwable) {
                running.store(false)
                nativeState = null
                waveOutReset(hwo)
                for (i in 0 until preparedCount) {
                    waveOutUnprepareHeader(hwo, headers[i].ptr, hdrSize)
                }
                waveOutClose(hwo)
                CloseHandle(eventHandle)
                for (i in 0 until BUFFER_COUNT) {
                    nativeHeap.free(buffers[i].rawValue)
                    nativeHeap.free(headers[i].rawPtr)
                }
                if (t is Error) throw t
                if (t is UnsupportedBackendCapabilityException) throw t
                throw UnsupportedBackendCapabilityException(
                    capability = "audio.output",
                    backendName = "Windows",
                    message = "WinMM audio startup failed: ${t.message}",
                    cause = t
                )
            }
        }
    }

    private fun fillAndSubmitHeader(
        state: NativeState,
        index: Int,
        hdrSize: UInt,
        floatScratch: FloatArray,
        pcmScratch: ByteArray
    ) {
        ring.readS16LeFrames(floatScratch, pcmScratch, config.bufferFrames)
        val buf = state.buffers[index]
        for (b in 0 until state.bufferBytes) {
            buf[b] = pcmScratch[b]
        }
        val hdr = state.headers[index]
        hdr.dwFlags = hdr.dwFlags and WHDR_DONE.toUInt().inv()
        val writeRc = waveOutWrite(state.waveOut, hdr.ptr, hdrSize)
        if (writeRc != MMSYSERR_NOERROR.toUInt() && running.load()) {
            catchLogger.debug("WinMM waveOutWrite returned error=$writeRc on slot $index")
        }
    }

    private fun feederLoop(state: NativeState) {
        val hdrSize = sizeOf<WAVEHDR>().toUInt()
        val floatScratch = FloatArray(config.bufferFrames * config.channels)
        val pcmScratch = ByteArray(state.bufferBytes)
        while (running.load()) {
            WaitForSingleObject(state.eventHandle, 50u)
            if (!running.load()) break
            for (i in 0 until BUFFER_COUNT) {
                if (!running.load()) break
                val hdr = state.headers[i]
                if ((hdr.dwFlags and WHDR_DONE.toUInt()) != 0u) {
                    fillAndSubmitHeader(state, i, hdrSize, floatScratch, pcmScratch)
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
        val stateToFree = stateLock.withLock {
            if (!running.exchange(false)) {
                ring.reset()
                return
            }
            nativeState.also { nativeState = null }
        } ?: return

        SetEvent(stateToFree.eventHandle)
        stateToFree.threadHandle?.let { thread ->
            WaitForSingleObject(thread, 1000u)
            CloseHandle(thread)
        }
        waveOutReset(stateToFree.waveOut)
        val hdrSize = sizeOf<WAVEHDR>().toUInt()
        for (i in 0 until BUFFER_COUNT) {
            waveOutUnprepareHeader(stateToFree.waveOut, stateToFree.headers[i].ptr, hdrSize)
        }
        waveOutClose(stateToFree.waveOut)
        CloseHandle(stateToFree.eventHandle)
        for (i in 0 until BUFFER_COUNT) {
            nativeHeap.free(stateToFree.buffers[i].rawValue)
            nativeHeap.free(stateToFree.headers[i].rawPtr)
        }
        ring.reset()
    }

    override fun close() {
        if (closed.exchange(true)) return
        stop()
    }

    internal companion object {
        private const val BUFFER_COUNT = 2

        fun hasWaveOutDevices(): Boolean = waveOutGetNumDevs() > 0u
    }
}
