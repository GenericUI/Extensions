@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.media.audio

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.cstr
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.value
import platform.posix.RTLD_LAZY
import platform.posix.dlclose
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.pthread_create
import platform.posix.pthread_join
import platform.posix.pthread_t
import platform.posix.pthread_tVar
import kotlin.concurrent.atomics.AtomicBoolean

private val catchLogger = NullLogger("genericui:media:audio")

private val linuxAudioFeederEntry = staticCFunction<COpaquePointer?, COpaquePointer?> { param ->
    val runner = param?.asStableRef<() -> Unit>()?.let { ref ->
        val action = ref.get()
        ref.dispose()
        action
    }
    runner?.invoke()
    null
}

/**
 * Linux (`linuxX64` & `linuxArm64`) [AudioOutputStream] using `dlopen("libasound.so.2")`
 * (`snd_pcm_open`/`snd_pcm_set_params`/`snd_pcm_writei`), with fallback to `libpulse-simple.so.0`
 * (`pa_simple_new`/`pa_simple_write`). Fails fast with [UnsupportedBackendCapabilityException]
 * if neither audio library or audio device/daemon is available.
 */
internal class LinuxAudioOutputStream(
    override val config: AudioOutputConfig
) : AudioOutputStream {

    private sealed class ActiveBackend {
        class Alsa(
            val handle: COpaquePointer,
            val writei: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>, ULong) -> Long>>,
            val recover: CPointer<CFunction<(COpaquePointer?, Int, Int) -> Int>>?,
            val drop: CPointer<CFunction<(COpaquePointer?) -> Int>>?,
            val close: CPointer<CFunction<(COpaquePointer?) -> Int>>?
        ) : ActiveBackend()

        class PulseSimple(
            val handle: COpaquePointer,
            val write: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>, ULong, CPointer<IntVar>?) -> Int>>,
            val free: CPointer<CFunction<(COpaquePointer?) -> Unit>>?
        ) : ActiveBackend()
    }

    private val stateLock = KNodePlatformLock()
    private val ring = SpscAudioRingBuffer(config.bufferFrames * 4, config.channels)
    private val running = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private var activeBackend: ActiveBackend? = null
    private var hasFeederThread: Boolean = false
    private var feederTid: pthread_t = 0u

    override val isRunning: Boolean
        get() = running.load()

    override val underrunCount: Long
        get() = ring.underrunCount

    override fun start() {
        stateLock.withLock {
            check(!closed.load()) { "AudioOutputStream is closed." }
            if (running.load()) return

            var alsaError: String? = null
            val backend: ActiveBackend = tryOpenAlsa(
                onFailure = { reason -> alsaError = reason }
            ) ?: tryOpenPulseSimple(alsaError)

            activeBackend = backend
            running.store(true)

            val ref = StableRef.create { feederLoop(backend) }
            val rc = memScoped {
                val tidVar = alloc<pthread_tVar>()
                val res = pthread_create(tidVar.ptr, null, linuxAudioFeederEntry, ref.asCPointer())
                if (res == 0) {
                    feederTid = tidVar.value
                    hasFeederThread = true
                }
                res
            }
            if (rc != 0) {
                ref.dispose()
                running.store(false)
                activeBackend = null
                closeBackendHandle(backend)
                throw UnsupportedBackendCapabilityException(
                    capability = "audio.output",
                    backendName = "Linux",
                    message = "Failed to spawn Linux audio feeder pthread (errno=$rc)."
                )
            }
        }
    }

    private fun tryOpenAlsa(onFailure: (String) -> Unit): ActiveBackend.Alsa? {
        val mod = dlopen("libasound.so.2", RTLD_LAZY) ?: dlopen("libasound.so", RTLD_LAZY)
        if (mod == null) {
            onFailure("libasound.so.2 not found")
            return null
        }
        val fnOpen: CPointer<CFunction<(CPointer<COpaquePointerVar>?, CPointer<ByteVar>, Int, Int) -> Int>>? =
            dlsym(mod, "snd_pcm_open")?.reinterpret()
        val fnSetParams: CPointer<CFunction<(COpaquePointer?, Int, Int, UInt, UInt, Int, UInt) -> Int>>? =
            dlsym(mod, "snd_pcm_set_params")?.reinterpret()
        val fnWritei: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>, ULong) -> Long>>? =
            dlsym(mod, "snd_pcm_writei")?.reinterpret()
        val fnRecover: CPointer<CFunction<(COpaquePointer?, Int, Int) -> Int>>? =
            dlsym(mod, "snd_pcm_recover")?.reinterpret()
        val fnDrop: CPointer<CFunction<(COpaquePointer?) -> Int>>? =
            dlsym(mod, "snd_pcm_drop")?.reinterpret()
        val fnClose: CPointer<CFunction<(COpaquePointer?) -> Int>>? =
            dlsym(mod, "snd_pcm_close")?.reinterpret()

        if (fnOpen == null || fnSetParams == null || fnWritei == null) {
            onFailure("libasound.so.2 missing required snd_pcm symbols")
            return null
        }

        return memScoped {
            val handleVar = alloc<COpaquePointerVar>()
            // SND_PCM_STREAM_PLAYBACK = 0, mode = 0 (blocking on feeder thread)
            val openRc = fnOpen(handleVar.ptr, "default".cstr.ptr, 0, 0)
            if (openRc < 0 || handleVar.value == null) {
                onFailure("snd_pcm_open('default') failed ($openRc)")
                return@memScoped null
            }
            val handle = handleVar.value!!
            // SND_PCM_FORMAT_S16_LE = 2, SND_PCM_ACCESS_RW_INTERLEAVED = 3
            val latencyUs = ((config.bufferFrames.toLong() * 1_000_000L) / config.sampleRate.toLong())
                .coerceIn(5_000L, 250_000L).toUInt()
            val setRc = fnSetParams(
                handle,
                2,
                3,
                config.channels.toUInt(),
                config.sampleRate.toUInt(),
                1,
                latencyUs
            )
            if (setRc < 0) {
                fnClose?.invoke(handle)
                onFailure("snd_pcm_set_params failed ($setRc)")
                return@memScoped null
            }
            ActiveBackend.Alsa(handle, fnWritei, fnRecover, fnDrop, fnClose)
        }
    }

    private fun tryOpenPulseSimple(alsaReason: String?): ActiveBackend.PulseSimple {
        val mod = dlopen("libpulse-simple.so.0", RTLD_LAZY) ?: dlopen("libpulse-simple.so", RTLD_LAZY)
            ?: throw UnsupportedBackendCapabilityException(
                capability = "audio.output",
                backendName = "Linux",
                message = "Linux audio output unavailable: ${alsaReason ?: "ALSA failed"} and libpulse-simple.so.0 was not found."
            )

        val fnNew: CPointer<CFunction<(
            CPointer<ByteVar>?,
            CPointer<ByteVar>,
            Int,
            CPointer<ByteVar>?,
            CPointer<ByteVar>,
            CPointer<ByteVar>,
            CPointer<ByteVar>?,
            CPointer<ByteVar>?,
            CPointer<IntVar>?
        ) -> COpaquePointer?>>? = dlsym(mod, "pa_simple_new")?.reinterpret()
        val fnWrite: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>, ULong, CPointer<IntVar>?) -> Int>>? =
            dlsym(mod, "pa_simple_write")?.reinterpret()
        val fnFree: CPointer<CFunction<(COpaquePointer?) -> Unit>>? =
            dlsym(mod, "pa_simple_free")?.reinterpret()

        if (fnNew == null || fnWrite == null) {
            throw UnsupportedBackendCapabilityException(
                capability = "audio.output",
                backendName = "Linux",
                message = "libpulse-simple.so.0 is missing pa_simple_new/pa_simple_write (${alsaReason ?: "ALSA unavailable"})."
            )
        }

        return memScoped {
            // struct pa_sample_spec { uint32_t format; uint32_t rate; uint8_t channels; } (12 bytes)
            val ss = allocArray<ByteVar>(12)
            for (i in 0 until 12) ss[i] = 0
            writeLe32(ss, 0, 3) // PA_SAMPLE_S16LE = 3
            writeLe32(ss, 4, config.sampleRate)
            ss[8] = config.channels.toByte()

            // struct pa_buffer_attr { uint32_t maxlength, tlength, prebuf, minreq, fragsize; } (20 bytes)
            val attr = allocArray<ByteVar>(20)
            val periodBytes = config.bufferFrames * config.channels * 2
            writeLe32(attr, 0, -1)
            writeLe32(attr, 4, periodBytes * 2)
            writeLe32(attr, 8, -1)
            writeLe32(attr, 12, periodBytes)
            writeLe32(attr, 16, -1)

            val errVar = alloc<IntVar>()
            errVar.value = 0
            // PA_STREAM_PLAYBACK = 1
            val handle = fnNew(
                null,
                "GenericUI".cstr.ptr,
                1,
                null,
                "AudioOutput".cstr.ptr,
                ss,
                null,
                attr,
                errVar.ptr
            )
            if (handle == null) {
                throw UnsupportedBackendCapabilityException(
                    capability = "audio.output",
                    backendName = "Linux",
                    message = "Linux audio output failed: ${alsaReason ?: "ALSA failed"}, pa_simple_new error=${errVar.value}."
                )
            }
            ActiveBackend.PulseSimple(handle, fnWrite, fnFree)
        }
    }

    private fun feederLoop(backend: ActiveBackend) {
        val frameCount = config.bufferFrames
        val sampleCount = frameCount * config.channels
        val byteCount = sampleCount * 2
        val floatScratch = FloatArray(sampleCount)
        val pcmBytes = ByteArray(byteCount)

        memScoped {
            val nativeBuf = allocArray<ByteVar>(byteCount)
            val errVar = alloc<IntVar>()
            while (running.load()) {
                ring.readS16LeFrames(floatScratch, pcmBytes, frameCount)
                if (!running.load()) break
                for (i in 0 until byteCount) {
                    nativeBuf[i] = pcmBytes[i]
                }
                when (backend) {
                    is ActiveBackend.Alsa -> {
                        var offsetBytes = 0
                        var remainingFrames = frameCount
                        while (remainingFrames > 0 && running.load()) {
                            val written = backend.writei(
                                backend.handle,
                                (nativeBuf + offsetBytes) ?: nativeBuf,
                                remainingFrames.toULong()
                            )
                            if (written < 0L) {
                                ring.recordUnderrun()
                                val recovered = backend.recover?.invoke(backend.handle, written.toInt(), 1) ?: -1
                                if (recovered < 0) {
                                    catchLogger.debug("ALSA snd_pcm_writei failed unrecoverably ($written)")
                                    return@memScoped
                                }
                            } else if (written == 0L) {
                                break
                            } else {
                                val framesDone = written.toInt()
                                remainingFrames -= framesDone
                                offsetBytes += framesDone * config.channels * 2
                            }
                        }
                    }
                    is ActiveBackend.PulseSimple -> {
                        errVar.value = 0
                        val rc = backend.write(backend.handle, nativeBuf, byteCount.toULong(), errVar.ptr)
                        if (rc < 0) {
                            catchLogger.debug("PulseAudio pa_simple_write failed (err=${errVar.value})")
                            break
                        }
                    }
                }
            }
        }
    }

    private fun closeBackendHandle(backend: ActiveBackend) {
        when (backend) {
            is ActiveBackend.Alsa -> {
                backend.drop?.invoke(backend.handle)
                backend.close?.invoke(backend.handle)
            }
            is ActiveBackend.PulseSimple -> {
                backend.free?.invoke(backend.handle)
            }
        }
    }

    override fun writeFloatPcm(samples: FloatArray, offset: Int, frameCount: Int): Int {
        check(!closed.load()) { "AudioOutputStream is closed." }
        return ring.writeFrames(samples, offset, frameCount)
    }

    override fun bufferedFrames(): Int = ring.bufferedFrames()

    override fun stop() {
        var backendToClose: ActiveBackend? = null
        var joinThread = false
        var tidToJoin: pthread_t = 0u
        stateLock.withLock {
            if (!running.exchange(false)) {
                ring.reset()
                return
            }
            backendToClose = activeBackend
            activeBackend = null
            joinThread = hasFeederThread
            tidToJoin = feederTid
            hasFeederThread = false
        }
        val backend = backendToClose
        if (backend is ActiveBackend.Alsa) {
            backend.drop?.invoke(backend.handle)
        }
        if (joinThread) {
            pthread_join(tidToJoin, null)
        }
        backend?.let { closeBackendHandle(it) }
        ring.reset()
    }

    override fun close() {
        if (closed.exchange(true)) return
        stop()
    }

    private fun writeLe32(buf: CPointer<ByteVar>, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    internal companion object {
        fun hasAnyAudioLibrary(): Boolean {
            val alsa = dlopen("libasound.so.2", RTLD_LAZY) ?: dlopen("libasound.so", RTLD_LAZY)
            if (alsa != null) {
                dlclose(alsa)
                return true
            }
            val pulse = dlopen("libpulse-simple.so.0", RTLD_LAZY) ?: dlopen("libpulse-simple.so", RTLD_LAZY)
            if (pulse != null) {
                dlclose(pulse)
                return true
            }
            return false
        }
    }
}
