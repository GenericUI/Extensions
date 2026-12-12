package com.nexustools.genericui.swing

import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.io.KNodeReadable
import uk.co.caprica.vlcj.media.callback.nonseekable.NonSeekableCallbackMedia
import java.io.IOException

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
) : NonSeekableCallbackMedia(READ_BUFFER_BYTES) {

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
            try { readable.resume() } catch (_: Throwable) {}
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
                    try { readable.pause() } catch (_: Throwable) {}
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
            try { readable.resume() } catch (_: Throwable) {}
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
    fun signalAbort() {
        synchronized(lock) {
            aborted = true
            lock.notifyAll()
        }
    }

    fun closeStream() {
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
            try { d.dispose() } catch (_: Throwable) {}
        }
        try { readable.close() } catch (_: Throwable) {}
    }

    companion object {
        const val READ_BUFFER_BYTES: Int = 65536
        const val DEFAULT_QUEUE_CAPACITY_BYTES: Int = 512 * 1024
    }
}
