package com.nexustools.genericui.swing

import com.nexustools.genericui.ext.media.mkv.MatroskaInterleavingAdapter
import com.nexustools.genericui.ext.media.mkv.SeekableMediaByteSource
import uk.co.caprica.vlcj.media.callback.CallbackMedia
import uk.co.caprica.vlcj.media.callback.seekable.SeekableCallbackMedia
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

/**
 * JVM/Swing `vlcj` callback media wrapper for local non-interleaved MKV/WebM files.
 * Returns `null` from [tryOpen] for non-MKV or properly interleaved files so the caller falls
 * back to direct path playback with zero overhead.
 */
internal object SwingVlcLocalMkvCallbackMedia {
    private const val OPEN_PROBE_BYTES: Int = 256 * 1024

    fun tryOpen(urlOrPath: String): CallbackMedia? {
        val file = resolveLocalFile(urlOrPath) ?: return null
        if (!isMkvExtension(file.name) || !file.isFile) return null
        val total = file.length()
        if (total <= 32L) return null

        val raf = try {
            RandomAccessFile(file, "r")
        } catch (_: IOException) {
            return null
        }
        var kept = false
        try {
            val probeLen = minOf(OPEN_PROBE_BYTES.toLong(), total).toInt()
            val probe = readExactAt(raf, 0L, probeLen) ?: return null
            val closed = AtomicBoolean(false)
            val cacheKey = "${file.absolutePath}:$total:${file.lastModified()}"
            val source = object : SeekableMediaByteSource {
                override val totalLength: Long = total

                override val cacheKey: String = cacheKey

                override fun readAt(offset: Long, maxBytes: Int): ByteArray? =
                    if (closed.get()) null else readExactAt(raf, offset, maxBytes)

                override fun isCancelled(): Boolean = closed.get()
            }
            val adapter = MatroskaInterleavingAdapter.tryCreate(source, probe) ?: return null
            kept = true
            return LocalMkvCallbackMedia(raf, adapter, closed)
        } finally {
            if (!kept) {
                try {
                    raf.close()
                } catch (_: IOException) {
                    // Closing unused handle on fallback.
                }
            }
        }
    }

    private fun isMkvExtension(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".mkv") || lower.endsWith(".webm")
    }

    private fun resolveLocalFile(urlOrPath: String): File? {
        val trimmed = urlOrPath.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("file://", ignoreCase = true)) {
            return try {
                File(URI(trimmed))
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        if (trimmed.contains("://")) return null
        return File(trimmed)
    }

    private fun readExactAt(raf: RandomAccessFile, offset: Long, maxBytes: Int): ByteArray? {
        if (offset < 0L || maxBytes <= 0) return null
        return synchronized(raf) {
            try {
                if (offset >= raf.length()) return@synchronized null
                raf.seek(offset)
                val out = ByteArray(maxBytes)
                val readCount = raf.read(out, 0, maxBytes)
                if (readCount <= 0) {
                    null
                } else if (readCount == maxBytes) {
                    out
                } else {
                    out.copyOf(readCount)
                }
            } catch (_: IOException) {
                null
            }
        }
    }

    private class LocalMkvCallbackMedia(
        private val raf: RandomAccessFile,
        private val adapter: MatroskaInterleavingAdapter,
        private val closed: AtomicBoolean
    ) : SeekableCallbackMedia() {
        override fun onGetSize(): Long = adapter.virtualLength

        override fun onOpen(): Boolean = !closed.get()

        override fun onRead(buffer: ByteArray, bufferSize: Int): Int {
            if (closed.get()) return -1
            return adapter.read(buffer, 0, bufferSize)
        }

        override fun onSeek(offset: Long): Boolean {
            if (closed.get()) return false
            return adapter.seek(offset)
        }

        override fun onClose() {
            if (!closed.compareAndSet(false, true)) return
            synchronized(raf) {
                try {
                    raf.close()
                } catch (_: IOException) {
                    // Expected on close.
                }
            }
        }
    }
}
