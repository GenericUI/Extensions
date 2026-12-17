@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.concurrent.atomics.ExperimentalAtomicApi::class
)

package com.nexustools.genericui.ext.media.desktop.libvlc

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.io.KNodeReadable
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.memcpy
import kotlin.concurrent.atomics.AtomicLong

private val catchLogger = NullLogger("genericui:media")

/**
 * Native desktop `libvlc_media_new_callbacks` bridge supporting both:
 * 1) Non-seekable progressive [KNodeReadable] streaming with bounded queue + `pause()`/`resume()` backpressure.
 * 2) Seekable in-memory [ByteArray] playback for embedded native resources (`seekCb` supported).
 *
 * Lifecycle: [markClosing] MUST be called before `libvlc_media_player_stop` to wake any blocked
 * `readCb`, and [dispose] MUST only be called strictly AFTER `libvlc_media_player_stop`,
 * `libvlc_media_player_set_media(player, null)`, and `libvlc_media_release(media)`.
 */
internal class NativeVlcReadableBridge private constructor(
    private val readable: KNodeReadable?,
    private val backingBytes: ByteArray?,
    private val contentLength: Long?,
    private val queueCapacityBytes: Int = DEFAULT_QUEUE_CAPACITY_BYTES
) {
    val streamId: Long = nextBridgeId.addAndFetch(1L)
    val syntheticUrl: String = "genericui-stream://knode/$streamId"
    val isSeekable: Boolean = backingBytes != null

    private val lockCond = NativeVlcMutexCond()

    private val chunkQueue = ArrayDeque<ByteArray>()
    private var headChunkOffset: Int = 0
    private var queuedBytes: Int = 0
    private var pausedByBackpressure: Boolean = false
    private var streamAttached: Boolean = false
    private var ended: Boolean = false
    private var streamError: Throwable? = null
    private var byteReadPos: Long = 0L

    @kotlin.concurrent.Volatile
    private var closing: Boolean = false

    @kotlin.concurrent.Volatile
    private var disposed: Boolean = false

    private val disposables = mutableListOf<KNodeDisposable>()
    private var selfStableRef: StableRef<NativeVlcReadableBridge>? = null

    fun createVlcMedia(vlcInstance: COpaquePointer?): COpaquePointer? {
        if (vlcInstance == null || closing || disposed) return null
        if (selfStableRef == null) {
            selfStableRef = StableRef.create(this)
        }
        val opaque = selfStableRef?.asCPointer() ?: return null
        return LibVlcBindings.libvlc_media_new_callbacks(
            instance = vlcInstance,
            openCb = vlcReadableOpenCb.reinterpret(),
            readCb = vlcReadableReadCb.reinterpret(),
            seekCb = if (isSeekable) vlcReadableSeekCb.reinterpret() else null,
            closeCb = vlcReadableCloseCb.reinterpret(),
            opaque = opaque
        )
    }

    internal fun handleOpen(datap: CPointer<COpaquePointerVar>?, sizep: CPointer<ULongVar>?, opaque: COpaquePointer?): Int {
        if (closing || disposed) return -1
        datap?.pointed?.value = opaque
        val sizeVal: ULong = when {
            backingBytes != null -> backingBytes.size.toULong()
            contentLength != null && contentLength >= 0L -> contentLength.toULong()
            else -> ULong.MAX_VALUE
        }
        sizep?.pointed?.value = sizeVal

        if (backingBytes != null) {
            lockCond.lock()
            byteReadPos = 0L
            lockCond.unlock()
            return 0
        }

        val src = readable ?: return -1
        var shouldAttach = false
        lockCond.lock()
        if (!streamAttached && !closing) {
            streamAttached = true
            shouldAttach = true
        }
        lockCond.unlock()

        if (shouldAttach) {
            disposables.add(
                src.onEnd {
                    lockCond.lock()
                    ended = true
                    lockCond.broadcast()
                    lockCond.unlock()
                }
            )
            disposables.add(
                src.onClose {
                    lockCond.lock()
                    ended = true
                    lockCond.broadcast()
                    lockCond.unlock()
                }
            )
            disposables.add(
                src.onError { err ->
                    lockCond.lock()
                    streamError = err
                    ended = true
                    lockCond.broadcast()
                    lockCond.unlock()
                }
            )
            disposables.add(
                src.onData { buf ->
                    val bytes = buf.toByteArray()
                    if (bytes.isEmpty()) return@onData
                    var shouldPause = false
                    lockCond.lock()
                    if (!closing) {
                        chunkQueue.addLast(bytes)
                        queuedBytes += bytes.size
                        if (queuedBytes >= queueCapacityBytes && !pausedByBackpressure) {
                            pausedByBackpressure = true
                            shouldPause = true
                        }
                        lockCond.broadcast()
                    }
                    lockCond.unlock()
                    if (shouldPause) {
                        try { src.pause() } catch (caughtEx1: Throwable) { if (caughtEx1 is CancellationException) throw caughtEx1; if (caughtEx1 is Error) throw caughtEx1; catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}") }
                    }
                }
            )
            if (src.isEnded) {
                lockCond.lock()
                ended = true
                lockCond.broadcast()
                lockCond.unlock()
            }
            try { src.resume() } catch (caughtEx2: Throwable) { if (caughtEx2 is CancellationException) throw caughtEx2; if (caughtEx2 is Error) throw caughtEx2; catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}") }
        }
        return 0
    }

    internal fun handleRead(buf: CPointer<ByteVar>?, len: ULong): Long {
        if (buf == null || len == 0uL) return 0L
        if (closing || disposed) return 0L

        val backing = backingBytes
        if (backing != null) {
            lockCond.lock()
            val remaining = (backing.size.toLong() - byteReadPos).coerceAtLeast(0L)
            if (remaining <= 0L || closing) {
                lockCond.unlock()
                return 0L
            }
            val toCopy = minOf(len, remaining.toULong(), 65536uL).toInt()
            val pos = byteReadPos.toInt()
            byteReadPos += toCopy.toLong()
            lockCond.unlock()
            if (toCopy > 0) {
                backing.usePinned { pinned ->
                    memcpy(buf, pinned.addressOf(pos), toCopy.toULong())
                }
            }
            return toCopy.toLong()
        }

        var shouldResume = false
        var copied = 0
        var isError = false
        lockCond.lock()
        while (!closing && chunkQueue.isEmpty() && !ended && streamError == null) {
            lockCond.wait()
        }
        if (closing) {
            lockCond.unlock()
            return 0L
        }
        if (chunkQueue.isEmpty()) {
            isError = streamError != null
            lockCond.unlock()
            return if (isError) -1L else 0L
        }
        val head = chunkQueue.first()
        val maxRead = minOf(len, (head.size - headChunkOffset).toULong(), 65536uL).toInt()
        val copyOffset = headChunkOffset
        headChunkOffset += maxRead
        copied = maxRead
        if (headChunkOffset >= head.size) {
            chunkQueue.removeFirst()
            queuedBytes = (queuedBytes - head.size).coerceAtLeast(0)
            headChunkOffset = 0
        }
        if (pausedByBackpressure && queuedBytes <= queueCapacityBytes / 2) {
            pausedByBackpressure = false
            shouldResume = true
        }
        lockCond.unlock()

        if (copied > 0) {
            head.usePinned { pinned ->
                memcpy(buf, pinned.addressOf(copyOffset), copied.toULong())
            }
        }
        if (shouldResume) {
            try { readable?.resume() } catch (caughtEx3: Throwable) { if (caughtEx3 is CancellationException) throw caughtEx3; if (caughtEx3 is Error) throw caughtEx3; catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}") }
        }
        return copied.toLong()
    }

    internal fun handleSeek(offset: ULong): Int {
        val backing = backingBytes ?: return -1
        if (closing || disposed || offset > backing.size.toULong()) return -1
        lockCond.lock()
        byteReadPos = offset.toLong()
        lockCond.unlock()
        return 0
    }

    internal fun handleClose() {
        markClosing()
    }

    /**
     * Signals any blocked `readCb` to wake up immediately prior to `libvlc_media_player_stop`.
     */
    fun markClosing() {
        lockCond.lock()
        closing = true
        lockCond.broadcast()
        lockCond.unlock()
    }

    /**
     * Releases all Kotlin/Native and POSIX resources and disposes the pinned [StableRef].
     * MUST only be invoked after `libvlc_media_player_stop`, `libvlc_media_player_set_media(player, null)`,
     * and `libvlc_media_release` have returned.
     */
    fun dispose() {
        if (disposed) return
        markClosing()
        disposed = true

        val toDispose = disposables.toList()
        disposables.clear()
        for (d in toDispose) {
            try { d.dispose() } catch (caughtEx4: Throwable) { if (caughtEx4 is CancellationException) throw caughtEx4; if (caughtEx4 is Error) throw caughtEx4; catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}") }
        }
        try { readable?.close() } catch (caughtEx5: Throwable) { if (caughtEx5 is CancellationException) throw caughtEx5; if (caughtEx5 is Error) throw caughtEx5; catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}") }

        lockCond.lock()
        chunkQueue.clear()
        queuedBytes = 0
        lockCond.unlock()

        selfStableRef?.dispose()
        selfStableRef = null

        lockCond.dispose()
    }

    companion object {
        const val DEFAULT_QUEUE_CAPACITY_BYTES: Int = 512 * 1024
        private val nextBridgeId = AtomicLong(0L)

        fun fromReadable(readable: KNodeReadable, contentLength: Long? = null): NativeVlcReadableBridge =
            NativeVlcReadableBridge(
                readable = readable,
                backingBytes = null,
                contentLength = contentLength
            )

        fun fromBytes(bytes: ByteArray): NativeVlcReadableBridge =
            NativeVlcReadableBridge(
                readable = null,
                backingBytes = bytes,
                contentLength = bytes.size.toLong()
            )
    }
}

private val vlcReadableOpenCb = staticCFunction { opaque: COpaquePointer?, datap: CPointer<COpaquePointerVar>?, sizep: CPointer<ULongVar>? ->
    val bridge = opaque?.asStableRef<NativeVlcReadableBridge>()?.get() ?: return@staticCFunction -1
    bridge.handleOpen(datap, sizep, opaque)
}

private val vlcReadableReadCb = staticCFunction { opaque: COpaquePointer?, buf: CPointer<ByteVar>?, len: ULong ->
    val bridge = opaque?.asStableRef<NativeVlcReadableBridge>()?.get() ?: return@staticCFunction 0L
    bridge.handleRead(buf, len)
}

private val vlcReadableSeekCb = staticCFunction { opaque: COpaquePointer?, offset: ULong ->
    val bridge = opaque?.asStableRef<NativeVlcReadableBridge>()?.get() ?: return@staticCFunction -1
    bridge.handleSeek(offset)
}

private val vlcReadableCloseCb = staticCFunction { opaque: COpaquePointer? ->
    val bridge = opaque?.asStableRef<NativeVlcReadableBridge>()?.get() ?: return@staticCFunction
    bridge.handleClose()
}
