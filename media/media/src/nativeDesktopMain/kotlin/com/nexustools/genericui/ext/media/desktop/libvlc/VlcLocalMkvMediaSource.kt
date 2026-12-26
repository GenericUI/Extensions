@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.concurrent.atomics.ExperimentalAtomicApi::class
)

package com.nexustools.genericui.ext.media.desktop.libvlc

import com.nexustools.genericui.ext.media.mkv.MatroskaInterleavingAdapter
import com.nexustools.genericui.ext.media.mkv.SeekableMediaByteSource
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.pointed
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.FILE
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.memcpy
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean

/**
 * Native desktop `libvlc_media_new_callbacks` wrapper for local non-interleaved MKV/WebM files.
 * Returns `null` from [tryCreate] for non-MKV or properly interleaved files so the caller falls
 * back to direct `libvlc_media_new_path`.
 */
internal class VlcLocalMkvMediaSource private constructor(
    private val file: CPointer<FILE>,
    private val adapter: MatroskaInterleavingAdapter,
    private val cancelledFlag: AtomicBoolean
) {
    private val lockCond = NativeVlcMutexCond()
    private val readScratchBuf = ByteArray(MAX_READ_COPY_BYTES)

    @Volatile
    private var closing: Boolean = false

    @Volatile
    private var disposed: Boolean = false

    @Volatile
    private var fileClosed: Boolean = false

    private var selfStableRef: StableRef<VlcLocalMkvMediaSource>? = null

    fun createVlcMedia(vlcInstance: COpaquePointer?): COpaquePointer? {
        if (vlcInstance == null || closing || disposed) return null
        if (selfStableRef == null) {
            selfStableRef = StableRef.create(this)
        }
        val opaque = selfStableRef?.asCPointer() ?: return null
        return LibVlcBindings.libvlc_media_new_callbacks(
            instance = vlcInstance,
            openCb = vlcLocalMkvOpenCb.reinterpret(),
            readCb = vlcLocalMkvReadCb.reinterpret(),
            seekCb = vlcLocalMkvSeekCb.reinterpret(),
            closeCb = vlcLocalMkvCloseCb.reinterpret(),
            opaque = opaque
        )
    }

    internal fun handleOpen(
        datap: CPointer<COpaquePointerVar>?,
        sizep: CPointer<ULongVar>?,
        opaque: COpaquePointer?
    ): Int {
        if (closing || disposed) return -1
        datap?.pointed?.value = opaque
        sizep?.pointed?.value = adapter.virtualLength.toULong()
        return 0
    }

    internal fun handleRead(buf: CPointer<ByteVar>?, len: ULong): Long {
        if (buf == null || len == 0uL) return 0L
        if (closing || disposed) return -1L
        val toRead = minOf(len, MAX_READ_COPY_BYTES.toULong()).toInt()
        val n = adapter.read(readScratchBuf, 0, toRead)
        if (n > 0) {
            readScratchBuf.usePinned { pinned ->
                memcpy(buf, pinned.addressOf(0), n.toULong())
            }
        }
        return n.toLong()
    }

    internal fun handleSeek(offset: ULong): Int {
        if (closing || disposed) return -1
        return if (adapter.seek(offset.toLong())) 0 else -1
    }

    internal fun handleClose() {
        closeFileOnce()
    }

    fun markClosing() {
        lockCond.lock()
        closing = true
        cancelledFlag.store(true)
        lockCond.unlock()
    }

    fun dispose() {
        markClosing()
        lockCond.lock()
        if (disposed) {
            lockCond.unlock()
            return
        }
        disposed = true
        val ref = selfStableRef
        selfStableRef = null
        lockCond.unlock()
        closeFileOnce()
        ref?.dispose()
    }

    private fun closeFileOnce() {
        lockCond.lock()
        val shouldClose = !fileClosed
        fileClosed = true
        lockCond.unlock()
        if (shouldClose) {
            fclose(file)
        }
    }

    companion object {
        private const val OPEN_PROBE_BYTES: Int = 256 * 1024
        private const val MAX_READ_COPY_BYTES: Int = 65_536

        fun isMkvExtension(path: String): Boolean {
            val lower = path.lowercase()
            return lower.endsWith(".mkv") || lower.endsWith(".webm")
        }

        fun tryCreate(path: String): VlcLocalMkvMediaSource? {
            if (!isMkvExtension(path)) return null
            val fp = fopen(path, "rb") ?: return null
            var kept = false
            try {
                if (fseek(fp, 0, SEEK_END) != 0) return null
                val total = ftell(fp)
                if (total <= 32L) return null
                if (fseek(fp, 0, SEEK_SET) != 0) return null

                val probeLen = minOf(OPEN_PROBE_BYTES.toLong(), total).toInt()
                val probe = readExactAt(fp, 0L, probeLen) ?: return null
                val cancelledFlag = AtomicBoolean(false)
                val source = object : SeekableMediaByteSource {
                    override val totalLength: Long = total

                    override val cacheKey: String = "$path:$total"

                    override fun readAt(offset: Long, maxBytes: Int): ByteArray? =
                        readExactAt(fp, offset, maxBytes)

                    override fun isCancelled(): Boolean = cancelledFlag.load()
                }
                val adapter = MatroskaInterleavingAdapter.tryCreate(source, probe) ?: return null
                kept = true
                return VlcLocalMkvMediaSource(fp, adapter, cancelledFlag)
            } finally {
                if (!kept) {
                    fclose(fp)
                }
            }
        }

        private fun readExactAt(fp: CPointer<FILE>, offset: Long, maxBytes: Int): ByteArray? {
            if (offset < 0L || maxBytes <= 0) return null
            if (fseek(fp, offset, SEEK_SET) != 0) return null
            val out = ByteArray(maxBytes)
            val readCount = out.usePinned { pinned ->
                fread(pinned.addressOf(0), 1u, maxBytes.toULong(), fp).toInt()
            }
            if (readCount <= 0) return null
            return if (readCount == maxBytes) out else out.copyOf(readCount)
        }
    }
}

private val vlcLocalMkvOpenCb = staticCFunction { opaque: COpaquePointer?, datap: CPointer<COpaquePointerVar>?, sizep: CPointer<ULongVar>? ->
    if (opaque == null) return@staticCFunction -1
    opaque.asStableRef<VlcLocalMkvMediaSource>().get().handleOpen(datap, sizep, opaque)
}

private val vlcLocalMkvReadCb = staticCFunction { opaque: COpaquePointer?, buf: CPointer<ByteVar>?, len: ULong ->
    if (opaque == null) return@staticCFunction -1L
    opaque.asStableRef<VlcLocalMkvMediaSource>().get().handleRead(buf, len)
}

private val vlcLocalMkvSeekCb = staticCFunction { opaque: COpaquePointer?, offset: ULong ->
    if (opaque == null) return@staticCFunction -1
    opaque.asStableRef<VlcLocalMkvMediaSource>().get().handleSeek(offset)
}

private val vlcLocalMkvCloseCb = staticCFunction { opaque: COpaquePointer? ->
    if (opaque == null) return@staticCFunction
    opaque.asStableRef<VlcLocalMkvMediaSource>().get().handleClose()
}
