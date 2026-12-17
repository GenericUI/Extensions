package com.nexustools.genericui.android

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import android.media.MediaDataSource
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

private val catchLogger = NullLogger("genericui:media")

/**
 * Progressive caching [MediaDataSource] for HTTP streams without `Content-Range` support.
 *
 * Streams the HTTP response sequentially into a temporary cache file on a background daemon
 * thread while allowing Android [android.media.MediaPlayer]'s extractors to seek freely backward
 * and forward across buffered bytes without triggering [java.net.ProtocolException] reconnects.
 */
class AndroidProgressiveHttpMediaDataSource(
    cacheDir: File,
    val url: String,
    private val customStreamOpener: ((String) -> InputStream)? = null
) : MediaDataSource() {

    private val tempFile: File = File.createTempFile(
        "genericui_http_stream_",
        ".tmp",
        cacheDir.apply { mkdirs() }
    )
    private val stateLock = Object()
    private val readLock = Any()

    private var bytesWritten: Long = 0L
    private var downloadComplete: Boolean = false
    private var downloadError: Throwable? = null
    private var writerFinished: Boolean = false

    @Volatile
    private var closed: Boolean = false

    @Volatile
    private var activeConnection: HttpURLConnection? = null

    private var readerRaf: RandomAccessFile? = null

    private val writerThread: Thread = Thread(
        { pumpStreamToTempFile() },
        "GenericUI-HttpMediaStream"
    ).apply {
        isDaemon = true
        start()
    }

    private fun pumpStreamToTempFile() {
        var input: InputStream? = null
        var output: FileOutputStream? = null
        try {
            output = FileOutputStream(tempFile)
            input = if (customStreamOpener != null) {
                customStreamOpener.invoke(url)
            } else {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    setRequestProperty("Accept-Encoding", "identity")
                }
                activeConnection = conn
                if (closed) {
                    try { conn.disconnect() } catch (caughtEx1: Throwable) { if (caughtEx1 is CancellationException) throw caughtEx1; if (caughtEx1 is Error) throw caughtEx1; catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}") }
                    return
                }
                val status = conn.responseCode
                if (status !in 200..299) {
                    throw IOException("HTTP $status while streaming $url")
                }
                conn.inputStream
            }
            val buf = ByteArray(64 * 1024)
            while (!closed) {
                val read = input.read(buf)
                if (read < 0) break
                if (read == 0) continue
                output.write(buf, 0, read)
                synchronized(stateLock) {
                    bytesWritten += read.toLong()
                    stateLock.notifyAll()
                }
            }
            try { output.flush() } catch (caughtEx2: Throwable) { if (caughtEx2 is CancellationException) throw caughtEx2; if (caughtEx2 is Error) throw caughtEx2; catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}") }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            if (!closed) {
                synchronized(stateLock) {
                    downloadError = t
                    stateLock.notifyAll()
                }
            }
        } finally {
            try { input?.close() } catch (caughtEx3: Throwable) { if (caughtEx3 is CancellationException) throw caughtEx3; if (caughtEx3 is Error) throw caughtEx3; catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}") }
            try { output?.close() } catch (caughtEx4: Throwable) { if (caughtEx4 is CancellationException) throw caughtEx4; if (caughtEx4 is Error) throw caughtEx4; catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}") }
            val conn = activeConnection
            activeConnection = null
            if (conn != null) {
                try { conn.disconnect() } catch (caughtEx5: Throwable) { if (caughtEx5 is CancellationException) throw caughtEx5; if (caughtEx5 is Error) throw caughtEx5; catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}") }
            }
            var shouldDelete = false
            synchronized(stateLock) {
                downloadComplete = true
                writerFinished = true
                shouldDelete = closed
                stateLock.notifyAll()
            }
            if (shouldDelete) {
                try { tempFile.delete() } catch (caughtEx6: Throwable) { if (caughtEx6 is CancellationException) throw caughtEx6; if (caughtEx6 is Error) throw caughtEx6; catchLogger.debug("Recovered exception: ${caughtEx6.message ?: caughtEx6}") }
            }
        }
    }

    override fun getSize(): Long = synchronized(stateLock) {
        if (downloadComplete && downloadError == null) bytesWritten else -1L
    }

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (closed || position < 0L) return -1
        if (size <= 0) return 0

        val avail: Int
        synchronized(stateLock) {
            while (!closed && !downloadComplete && bytesWritten <= position) {
                stateLock.wait(200L)
            }
            if (!closed && !downloadComplete && bytesWritten < position + minOf(size, 4096).toLong()) {
                stateLock.wait(15L)
            }
            if (closed) return -1
            val currentWritten = bytesWritten
            if (currentWritten <= position) {
                val err = downloadError
                if (err != null && currentWritten == 0L) {
                    throw IOException("HTTP stream failed", err)
                }
                return -1
            }
            avail = (currentWritten - position).coerceAtMost(size.toLong()).toInt()
        }

        synchronized(readLock) {
            if (closed) return -1
            var raf = readerRaf
            if (raf == null) {
                raf = RandomAccessFile(tempFile, "r")
                readerRaf = raf
            }
            raf.seek(position)
            return raf.read(buffer, offset, avail)
        }
    }

    /**
     * Non-blocking abort helper safe to invoke from the main thread before tearing down
     * `MediaPlayer`, waking any blocked `readAt` calls immediately.
     */
    fun signalAbort() {
        if (closed) return
        closed = true
        synchronized(stateLock) {
            stateLock.notifyAll()
        }
        val conn = activeConnection
        activeConnection = null
        if (conn != null) {
            Thread { try { conn.disconnect() } catch (caughtEx7: Throwable) { if (caughtEx7 is CancellationException) throw caughtEx7; if (caughtEx7 is Error) throw caughtEx7; catchLogger.debug("Recovered exception: ${caughtEx7.message ?: caughtEx7}") } }.apply { isDaemon = true }.start()
        }
    }

    override fun close() {
        signalAbort()
        synchronized(readLock) {
            try { readerRaf?.close() } catch (caughtEx8: Throwable) { if (caughtEx8 is CancellationException) throw caughtEx8; if (caughtEx8 is Error) throw caughtEx8; catchLogger.debug("Recovered exception: ${caughtEx8.message ?: caughtEx8}") }
            readerRaf = null
        }
        val canDelete = synchronized(stateLock) { writerFinished }
        if (canDelete) {
            try { tempFile.delete() } catch (caughtEx9: Throwable) { if (caughtEx9 is CancellationException) throw caughtEx9; if (caughtEx9 is Error) throw caughtEx9; catchLogger.debug("Recovered exception: ${caughtEx9.message ?: caughtEx9}") }
        }
    }
}
