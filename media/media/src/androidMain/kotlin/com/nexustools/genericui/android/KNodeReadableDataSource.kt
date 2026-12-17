package com.nexustools.genericui.android

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.io.KNodeReadable
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

private val catchLogger = NullLogger("genericui:media")

/**
 * Media3 [BaseDataSource] streaming a non-seekable [KNodeReadable] directly into ExoPlayer
 * without writing temporary files.
 *
 * Uses a bounded blocking queue with `pause()`/`resume()` backpressure and a 128 KB offset-0
 * sniff buffer so Media3's extractors can probe container headers and reopen at offset 0.
 */
@OptIn(UnstableApi::class)
class KNodeReadableDataSource(
    private val readable: KNodeReadable,
    val mimeType: String? = null,
    private val contentLength: Long? = null,
    val sourceUri: Uri = Uri.parse("genericui-stream://knode/${nextStreamId.incrementAndGet()}"),
    private val queueCapacityBytes: Int = DEFAULT_QUEUE_CAPACITY_BYTES,
    private val sniffBufferCapacity: Int = DEFAULT_SNIFF_BUFFER_BYTES
) : BaseDataSource(/* isNetwork = */ false) {

    class Factory(
        private val dataSource: KNodeReadableDataSource
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = dataSource
    }

    private val lock = Object()
    private val chunkQueue = ArrayDeque<ByteArray>()
    private var headChunkOffset: Int = 0
    private var queuedBytes: Int = 0
    private var pausedByBackpressure: Boolean = false

    private val sniffBuffer = ByteArray(sniffBufferCapacity)
    private var sniffBufferLength: Int = 0
    private var queueStreamOffset: Long = 0L
    private var readPosition: Long = 0L

    private var streamAttached: Boolean = false
    private var ended: Boolean = false
    private var streamError: Throwable? = null
    private var opened: Boolean = false
    private var openedUri: Uri? = null

    @Volatile
    private var released: Boolean = false

    private val disposables = mutableListOf<KNodeDisposable>()

    private fun ensureStreamAttached() {
        var shouldResume = false
        synchronized(lock) {
            if (streamAttached || released) return
            streamAttached = true
            shouldResume = true
        }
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
                    if (released) return@onData
                    chunkQueue.addLast(bytes)
                    queuedBytes += bytes.size
                    if (queuedBytes >= queueCapacityBytes && !pausedByBackpressure) {
                        pausedByBackpressure = true
                        shouldPause = true
                    }
                    lock.notifyAll()
                }
                if (shouldPause) {
                    try { readable.pause() } catch (caughtEx1: Throwable) { if (caughtEx1 is CancellationException) throw caughtEx1; if (caughtEx1 is Error) throw caughtEx1; catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}") }
                }
            }
        )
        if (readable.isEnded) {
            synchronized(lock) {
                ended = true
                lock.notifyAll()
            }
        }
        if (shouldResume) {
            try { readable.resume() } catch (caughtEx2: Throwable) { if (caughtEx2 is CancellationException) throw caughtEx2; if (caughtEx2 is Error) throw caughtEx2; catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}") }
        }
    }

    fun createProgressiveMediaSource(): ProgressiveMediaSource {
        val mediaItemBuilder = MediaItem.Builder().setUri(sourceUri)
        val cleanMime = mimeType?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanMime != null) {
            mediaItemBuilder.setMimeType(cleanMime)
        }
        return ProgressiveMediaSource.Factory(Factory(this))
            .createMediaSource(mediaItemBuilder.build())
    }

    override fun open(dataSpec: DataSpec): Long {
        if (released) {
            throw IOException("KNodeReadableDataSource has been released")
        }
        ensureStreamAttached()
        transferInitializing(dataSpec)

        val requestedPos = dataSpec.position.coerceAtLeast(0L)
        synchronized(lock) {
            if (requestedPos > queueStreamOffset && requestedPos > sniffBufferLength.toLong()) {
                // Drain forward up to requestedPos if bounded, otherwise fail range request
                val skipTarget = requestedPos
                while (!released && queueStreamOffset < skipTarget) {
                    while (!released && chunkQueue.isEmpty() && !ended && streamError == null) {
                        lock.wait(200L)
                    }
                    if (released || chunkQueue.isEmpty()) break
                    val head = chunkQueue.first()
                    val availInHead = head.size - headChunkOffset
                    val needToSkip = (skipTarget - queueStreamOffset).toInt().coerceAtMost(availInHead)
                    recordSniffBytesLocked(head, headChunkOffset, needToSkip)
                    headChunkOffset += needToSkip
                    queueStreamOffset += needToSkip.toLong()
                    if (headChunkOffset >= head.size) {
                        chunkQueue.removeFirst()
                        queuedBytes = (queuedBytes - head.size).coerceAtLeast(0)
                        headChunkOffset = 0
                    }
                }
                if (queueStreamOffset < requestedPos && requestedPos > sniffBufferLength.toLong()) {
                    throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
                }
            } else if (requestedPos < queueStreamOffset && requestedPos >= sniffBufferLength.toLong()) {
                throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            }
            readPosition = requestedPos
            opened = true
            openedUri = dataSpec.uri
        }

        transferStarted(dataSpec)
        val knownLen = contentLength?.takeIf { it > 0L }
        return if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else if (knownLen != null) {
            (knownLen - requestedPos).coerceAtLeast(0L)
        } else {
            C.LENGTH_UNSET.toLong()
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (released) return C.RESULT_END_OF_INPUT

        var shouldResume = false
        val copied: Int
        synchronized(lock) {
            if (readPosition < sniffBufferLength.toLong()) {
                val sniffOffset = readPosition.toInt()
                val availSniff = (sniffBufferLength - sniffOffset).coerceAtMost(length)
                System.arraycopy(sniffBuffer, sniffOffset, buffer, offset, availSniff)
                readPosition += availSniff.toLong()
                copied = availSniff
            } else {
                while (!released && chunkQueue.isEmpty() && !ended && streamError == null) {
                    lock.wait(200L)
                }
                if (released) return C.RESULT_END_OF_INPUT
                if (chunkQueue.isEmpty()) {
                    val err = streamError
                    if (err != null) {
                        throw IOException("KNodeReadable stream failed", err)
                    }
                    return C.RESULT_END_OF_INPUT
                }
                val head = chunkQueue.first()
                val avail = (head.size - headChunkOffset).coerceAtMost(length)
                System.arraycopy(head, headChunkOffset, buffer, offset, avail)
                recordSniffBytesLocked(head, headChunkOffset, avail)
                headChunkOffset += avail
                queueStreamOffset += avail.toLong()
                readPosition += avail.toLong()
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
        }

        if (shouldResume) {
            try { readable.resume() } catch (caughtEx3: Throwable) { if (caughtEx3 is CancellationException) throw caughtEx3; if (caughtEx3 is Error) throw caughtEx3; catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}") }
        }
        if (copied > 0) {
            bytesTransferred(copied)
        }
        return copied
    }

    private fun recordSniffBytesLocked(src: ByteArray, srcOffset: Int, count: Int) {
        if (sniffBufferLength >= sniffBufferCapacity || count <= 0) return
        val writeAt = queueStreamOffset.toInt()
        if (writeAt < 0 || writeAt >= sniffBufferCapacity) return
        val toCopy = count.coerceAtMost(sniffBufferCapacity - writeAt)
        if (toCopy > 0) {
            System.arraycopy(src, srcOffset, sniffBuffer, writeAt, toCopy)
            val endPos = writeAt + toCopy
            if (endPos > sniffBufferLength) {
                sniffBufferLength = endPos
            }
        }
    }

    override fun getUri(): Uri? = openedUri ?: sourceUri

    override fun close() {
        val wasOpened: Boolean
        synchronized(lock) {
            wasOpened = opened
            opened = false
            openedUri = null
        }
        if (wasOpened) {
            transferEnded()
        }
    }

    /**
     * Permanently aborts and releases the underlying [KNodeReadable] when the player replaces
     * its source or is disposed.
     */
    fun releaseStream() {
        val toDispose: List<KNodeDisposable>
        synchronized(lock) {
            if (released) return
            released = true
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
        const val DEFAULT_QUEUE_CAPACITY_BYTES: Int = 512 * 1024
        const val DEFAULT_SNIFF_BUFFER_BYTES: Int = 128 * 1024
        private val nextStreamId = AtomicLong(0L)
    }
}
