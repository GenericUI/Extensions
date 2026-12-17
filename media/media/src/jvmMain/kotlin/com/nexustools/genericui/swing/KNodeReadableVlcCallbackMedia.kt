package com.nexustools.genericui.swing

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.io.KNodeReadable
import uk.co.caprica.vlcj.media.callback.CallbackMedia
import uk.co.caprica.vlcj.media.callback.nonseekable.NonSeekableCallbackMedia
import uk.co.caprica.vlcj.media.callback.seekable.SeekableCallbackMedia
import java.io.IOException

private val catchLogger = NullLogger("genericui:media")

internal interface SwingManagedCallbackMedia : CallbackMedia {
    fun signalAbort()
    fun closeStream()
}

/**
 * Seekable, re-openable in-memory [SeekableCallbackMedia] backed by a fixed [ByteArray]
 * (e.g. `data:` URLs) for `libvlcj`.
 */
open class ByteArrayVlcCallbackMedia(
    private val bytes: ByteArray
) : SeekableCallbackMedia(KNodeReadableVlcCallbackMedia.READ_BUFFER_BYTES), SwingManagedCallbackMedia {

    private var position: Int = 0

    @Volatile
    private var aborted: Boolean = false

    override fun onGetSize(): Long = bytes.size.toLong()

    override fun onOpen(): Boolean {
        if (aborted) return false
        position = 0
        return true
    }

    override fun onRead(buffer: ByteArray, bufferSize: Int): Int {
        if (aborted) return -1
        val remaining = bytes.size - position
        if (remaining <= 0 || bufferSize <= 0) return -1
        val toCopy = minOf(remaining, bufferSize, buffer.size)
        System.arraycopy(bytes, position, buffer, 0, toCopy)
        position += toCopy
        return toCopy
    }

    override fun onSeek(offset: Long): Boolean {
        if (aborted || offset < 0L || offset > bytes.size.toLong()) return false
        position = offset.toInt()
        return true
    }

    override fun onClose() = Unit

    override fun signalAbort() {
        aborted = true
    }

    override fun closeStream() {
        aborted = true
    }
}

/**
 * `vlcj` [NonSeekableCallbackMedia] adapter streaming a [KNodeReadable] into `libvlcj`
 * using a 64 KB native copy buffer and a bounded blocking queue with `pause()`/`resume()`
 * backpressure.
 *
 * Must remain strongly pinned in [SwingVideoPlayerImpl.NativeVlcResources] /
 * [SwingAudioPlayerImpl.NativeVlcResources] until `mediaPlayer.controls().stop()` completes.
 */
open class KNodeReadableVlcCallbackMedia(
    private val readable: KNodeReadable,
    private val contentLength: Long? = null,
    private val queueCapacityBytes: Int = DEFAULT_QUEUE_CAPACITY_BYTES
) : NonSeekableCallbackMedia(READ_BUFFER_BYTES), SwingManagedCallbackMedia {

    private val lock = Object()
    private val chunkQueue = ArrayDeque<ByteArray>()
    private var headChunkOffset: Int = 0
    private var queuedBytes: Int = 0
    private var pausedByBackpressure: Boolean = false
    private var streamAttached: Boolean = false
    private var ended: Boolean = false
    private var streamError: Throwable? = null

    @Volatile
    private var aborted: Boolean = false

    private val disposables = mutableListOf<KNodeDisposable>()

    override fun onGetSize(): Long =
        contentLength?.takeIf { it >= 0L } ?: -1L

    override fun onOpen(): Boolean {
        if (aborted) return false
        var shouldResume = false
        synchronized(lock) {
            if (aborted) return false
            if (!streamAttached) {
                streamAttached = true
                shouldResume = true
            }
        }
        if (shouldResume) {
            attachListeners()
            try { readable.resume() } catch (caughtEx1: Throwable) { if (caughtEx1 is CancellationException) throw caughtEx1; if (caughtEx1 is Error) throw caughtEx1; catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}") }
        }
        return true
    }

    private fun attachListeners() {
        disposables.add(
            readable.onEnd {
                synchronized(lock) {
                    ended = true
                    lock.notifyAll()
                }
            }
        )
        disposables.add(
            readable.onClose {
                synchronized(lock) {
                    ended = true
                    lock.notifyAll()
                }
            }
        )
        disposables.add(
            readable.onError { err ->
                synchronized(lock) {
                    streamError = err
                    ended = true
                    lock.notifyAll()
                }
            }
        )
        disposables.add(
            readable.onData { buf ->
                val bytes = buf.toByteArray()
                if (bytes.isEmpty()) return@onData
                var shouldPause = false
                synchronized(lock) {
                    if (aborted) return@onData
                    chunkQueue.addLast(bytes)
                    queuedBytes += bytes.size
                    if (queuedBytes >= queueCapacityBytes && !pausedByBackpressure) {
                        pausedByBackpressure = true
                        shouldPause = true
                    }
                    lock.notifyAll()
                }
                if (shouldPause) {
                    try { readable.pause() } catch (caughtEx2: Throwable) { if (caughtEx2 is CancellationException) throw caughtEx2; if (caughtEx2 is Error) throw caughtEx2; catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}") }
                }
            }
        )
        if (readable.isEnded) {
            synchronized(lock) {
                ended = true
                lock.notifyAll()
            }
        }
    }

    override fun onRead(buffer: ByteArray, bufferSize: Int): Int {
        if (bufferSize <= 0) return 0
        if (aborted) return -1

        var shouldResume = false
        val copied: Int
        synchronized(lock) {
            while (!aborted && chunkQueue.isEmpty() && !ended && streamError == null) {
                try {
                    lock.wait(200L)
                } catch (_: InterruptedException) {
                    if (aborted) return -1
                }
            }
            if (aborted) return -1
            if (chunkQueue.isEmpty()) {
                val err = streamError
                if (err != null) {
                    throw IOException("KNodeReadable VLC stream error", err)
                }
                return -1
            }
            val head = chunkQueue.first()
            val avail = (head.size - headChunkOffset).coerceAtMost(bufferSize).coerceAtMost(buffer.size)
            System.arraycopy(head, headChunkOffset, buffer, 0, avail)
            headChunkOffset += avail
            copied = avail
            if (headChunkOffset >= head.size) {
                chunkQueue.removeFirst()
                queuedBytes = (queuedBytes - head.size).coerceAtLeast(0)
                headChunkOffset = 0
            }
            if (pausedByBackpressure && queuedBytes <= queueCapacityBytes / 2) {
                pausedByBackpressure = false
                shouldResume = true
            }
        }

        if (shouldResume) {
            try { readable.resume() } catch (caughtEx3: Throwable) { if (caughtEx3 is CancellationException) throw caughtEx3; if (caughtEx3 is Error) throw caughtEx3; catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}") }
        }
        return copied
    }

    override fun onClose() {
        closeStream()
    }

    /**
     * Non-blocking abort signal safe to invoke before `mediaPlayer.controls().stop()` so any
     * blocked `onRead` call unblocks promptly while keeping this instance pinned until stop finishes.
     */
    override fun signalAbort() {
        synchronized(lock) {
            aborted = true
            lock.notifyAll()
        }
    }

    override fun closeStream() {
        val toDispose: List<KNodeDisposable>
        synchronized(lock) {
            aborted = true
            chunkQueue.clear()
            queuedBytes = 0
            toDispose = disposables.toList()
            disposables.clear()
            lock.notifyAll()
        }
        for (d in toDispose) {
            try { d.dispose() } catch (caughtEx4: Throwable) { if (caughtEx4 is CancellationException) throw caughtEx4; if (caughtEx4 is Error) throw caughtEx4; catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}") }
        }
        try { readable.close() } catch (caughtEx5: Throwable) { if (caughtEx5 is CancellationException) throw caughtEx5; if (caughtEx5 is Error) throw caughtEx5; catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}") }
    }

    companion object {
        const val READ_BUFFER_BYTES: Int = 65536
        const val DEFAULT_QUEUE_CAPACITY_BYTES: Int = 512 * 1024
    }
}
