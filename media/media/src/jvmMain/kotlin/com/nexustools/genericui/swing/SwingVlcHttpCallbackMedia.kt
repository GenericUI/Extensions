package com.nexustools.genericui.swing

import com.nexustools.genericui.ext.media.mkv.MatroskaInterleavingAdapter
import com.nexustools.genericui.ext.media.mkv.SeekableMediaByteSource
import uk.co.caprica.vlcj.media.callback.CallbackMedia
import uk.co.caprica.vlcj.media.callback.nonseekable.NonSeekableCallbackMedia
import uk.co.caprica.vlcj.media.callback.seekable.SeekableCallbackMedia
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * JVM/Swing `vlcj` callback media source backed by discrete 4 MiB HTTP `Range` requests
 * for seekable (`206 Partial Content`) servers, with bounded backoff retries on mid-stream
 * truncation/errors (returning `-1` on retry exhaustion so LibVLC fires error instead of fake EOF),
 * and progressive non-seekable mode (`200 OK`) with `readTimeout = 15_000ms`.
 */
internal object SwingVlcHttpCallbackMedia {
    const val CHUNK_SIZE_BYTES: Long = 4L * 1024L * 1024L
    private const val CHUNK_CACHE_SLOTS: Int = 8
    const val CONNECT_TIMEOUT_MS: Int = 10_000
    const val READ_TIMEOUT_MS: Int = 15_000
    private const val MAX_REDIRECTS: Int = 5
    private val RETRY_BACKOFF_MS = longArrayOf(500L, 1_000L, 2_000L, 4_000L)
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    private val PLAYLIST_EXTENSIONS = listOf(".m3u8", ".m3u", ".mpd", ".pls", ".xspf", ".asx")

    fun shouldUseCallbackMedia(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return false
        }
        val pathOnly = trimmed.substringBefore('?').substringBefore('#').lowercase()
        return PLAYLIST_EXTENSIONS.none { ext -> pathOnly.endsWith(ext) }
    }

    fun isAdaptiveOrPlaylistContentType(contentType: String?): Boolean {
        val ct = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        return ct == "application/vnd.apple.mpegurl" ||
            ct == "application/x-mpegurl" ||
            ct == "audio/mpegurl" ||
            ct == "application/dash+xml" ||
            ct == "audio/x-scpls" ||
            ct == "application/xspf+xml" ||
            ct == "video/x-ms-asf"
    }

    fun parseContentRangeTotal(contentRange: String?): Long? {
        if (contentRange.isNullOrBlank()) return null
        val slashIdx = contentRange.lastIndexOf('/')
        if (slashIdx < 0 || slashIdx + 1 >= contentRange.length) return null
        val totalStr = contentRange.substring(slashIdx + 1).trim()
        if (totalStr == "*") return null
        return totalStr.toLongOrNull()
    }

    /**
     * Performs the initial discrete 4 MiB probe and returns a [CallbackMedia] instance,
     * or `null` if the URL is a playlist/adaptive stream or non-HTTP so the caller falls back
     * to standard URL loading.
     */
    fun open(url: String, headers: Map<String, String> = emptyMap()): CallbackMedia? {
        if (!shouldUseCallbackMedia(url)) return null
        val probeEnd = CHUNK_SIZE_BYTES - 1L
        val probe = openWithRedirects(url, headers, rangeHeader = "bytes=0-$probeEnd") ?: return null
        val conn = probe.connection
        val status = probe.statusCode
        if (isAdaptiveOrPlaylistContentType(conn.contentType)) {
            conn.disconnect()
            return null
        }

        if (status == 206) {
            val total = parseContentRangeTotal(conn.getHeaderField("Content-Range"))
            val etag = conn.getHeaderField("ETag")
            val lastModified = conn.getHeaderField("Last-Modified")
            if (total != null && total >= 0L) {
                val initialBytes = try {
                    readUpTo(conn.inputStream, CHUNK_SIZE_BYTES.toInt())
                } catch (_: IOException) {
                    null
                } finally {
                    conn.disconnect()
                }
                if (initialBytes != null) {
                    return SeekableRangeCallbackMedia(
                        resolvedUrl = probe.finalUrl,
                        headers = headers,
                        totalLength = total,
                        initialChunk = initialBytes,
                        sourceCacheKey = "${probe.finalUrl}:$total:${etag ?: lastModified ?: ""}"
                    )
                }
            } else {
                conn.disconnect()
            }
        }

        val progressive = if (status == 416) {
            conn.disconnect()
            openWithRedirects(probe.finalUrl, headers, rangeHeader = null) ?: return null
        } else {
            probe
        }

        if (progressive.statusCode !in 200..299) {
            progressive.connection.disconnect()
            return null
        }

        val expectedLen = progressive.connection.contentLengthLong.takeIf { it >= 0L }
        return ProgressiveHttpCallbackMedia(
            connection = progressive.connection,
            expectedLength = expectedLen
        )
    }

    private data class RedirectedConnection(
        val connection: HttpURLConnection,
        val statusCode: Int,
        val finalUrl: String
    )

    private fun openWithRedirects(
        startUrl: String,
        headers: Map<String, String>,
        rangeHeader: String?
    ): RedirectedConnection? {
        var currentUrl = startUrl
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            val conn = try {
                URI(currentUrl).toURL().openConnection() as HttpURLConnection
            } catch (_: Exception) {
                return null
            }
            conn.instanceFollowRedirects = false
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.requestMethod = "GET"
            for ((k, v) in headers) {
                conn.setRequestProperty(k, v)
            }
            if (rangeHeader != null) {
                conn.setRequestProperty("Range", rangeHeader)
            }
            val code = try {
                conn.responseCode
            } catch (_: IOException) {
                conn.disconnect()
                return null
            }
            if (code in REDIRECT_CODES && redirects < MAX_REDIRECTS) {
                val loc = conn.getHeaderField("Location")?.trim()
                conn.disconnect()
                if (!loc.isNullOrBlank()) {
                    currentUrl = try {
                        URI(currentUrl).resolve(loc).toString()
                    } catch (_: Exception) {
                        loc
                    }
                    redirects++
                    continue
                }
            }
            return RedirectedConnection(conn, code, currentUrl)
        }
        return null
    }

    private fun readUpTo(input: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val n = input.read(out, total, maxBytes - total)
            if (n < 0) break
            if (n == 0) continue
            total += n
        }
        return if (total == maxBytes) out else out.copyOf(total)
    }

    private class SeekableRangeCallbackMedia(
        private val resolvedUrl: String,
        private val headers: Map<String, String>,
        private val totalLength: Long,
        initialChunk: ByteArray,
        sourceCacheKey: String
    ) : SeekableCallbackMedia() {
        private val closed = AtomicBoolean(false)
        private val seekGen = AtomicLong(0L)
        private var offset: Long = 0L
        private val chunkCache = LinkedHashMap<Long, ByteArray>(CHUNK_CACHE_SLOTS + 1, 0.75f, true)
        private val mkvAdapter: MatroskaInterleavingAdapter?

        init {
            if (initialChunk.isNotEmpty()) {
                chunkCache[0L] = initialChunk
            }
            val byteSource = object : SeekableMediaByteSource {
                override val totalLength: Long = this@SeekableRangeCallbackMedia.totalLength

                override val cacheKey: String = sourceCacheKey

                override fun readAt(offset: Long, maxBytes: Int): ByteArray? {
                    if (closed.get() || offset < 0L || offset >= totalLength || maxBytes <= 0) return null
                    val alignedStart = alignChunkStart(offset)
                    val chunk = getOrFetchChunk(alignedStart, seekGen.get()) ?: return null
                    val localPos = (offset - alignedStart).toInt()
                    if (localPos !in 0 until chunk.size) return null
                    val copyLen = minOf(maxBytes, chunk.size - localPos)
                    return chunk.copyOfRange(localPos, localPos + copyLen)
                }

                override fun probeAt(offset: Long, maxBytes: Int): ByteArray? {
                    if (closed.get() || offset < 0L || offset >= totalLength || maxBytes <= 0) return null
                    val alignedStart = alignChunkStart(offset)
                    val cached = synchronized(chunkCache) { chunkCache[alignedStart] }
                    if (cached != null && (offset - alignedStart) < cached.size) {
                        val localPos = (offset - alignedStart).toInt()
                        val copyLen = minOf(maxBytes, cached.size - localPos)
                        return cached.copyOfRange(localPos, localPos + copyLen)
                    }
                    val endOffset = minOf(offset + maxBytes.toLong() - 1L, totalLength - 1L)
                    return fetchChunkWithRetry(offset, endOffset, seekGen.get())
                }

                override fun probeRanges(ranges: List<Pair<Long, Int>>): List<ByteArray?> {
                    if (ranges.isEmpty()) return emptyList()
                    val poolSize = minOf(8, ranges.size)
                    val gen = seekGen.get()
                    val pool = Executors.newFixedThreadPool(poolSize)
                    return try {
                        val tasks = ranges.map { (off, maxBytes) ->
                            Callable<ByteArray?> {
                                if (closed.get() || seekGen.get() != gen || off < 0L || off >= totalLength || maxBytes <= 0) {
                                    null
                                } else {
                                    val alignedStart = alignChunkStart(off)
                                    val cached = synchronized(chunkCache) { chunkCache[alignedStart] }
                                    if (cached != null && (off - alignedStart) < cached.size) {
                                        val localPos = (off - alignedStart).toInt()
                                        val copyLen = minOf(maxBytes, cached.size - localPos)
                                        cached.copyOfRange(localPos, localPos + copyLen)
                                    } else {
                                        val endOffset = minOf(off + maxBytes.toLong() - 1L, totalLength - 1L)
                                        fetchChunkWithRetry(off, endOffset, gen)
                                    }
                                }
                            }
                        }
                        pool.invokeAll(tasks).map { it.get() }
                    } finally {
                        pool.shutdownNow()
                    }
                }

                override fun isCancelled(): Boolean = closed.get()
            }
            mkvAdapter = MatroskaInterleavingAdapter.tryCreate(byteSource, initialChunk)
        }

        private fun alignChunkStart(pos: Long): Long = pos and (CHUNK_SIZE_BYTES - 1L).inv()

        private fun getOrFetchChunk(alignedStart: Long, gen: Long): ByteArray? {
            synchronized(chunkCache) {
                chunkCache[alignedStart]?.let { return it }
            }
            val endOffset = minOf(alignedStart + CHUNK_SIZE_BYTES - 1L, totalLength - 1L)
            val fetched = fetchChunkWithRetry(alignedStart, endOffset, gen) ?: return null
            synchronized(chunkCache) {
                chunkCache[alignedStart] = fetched
                while (chunkCache.size > CHUNK_CACHE_SLOTS) {
                    val it = chunkCache.entries.iterator()
                    if (it.hasNext()) {
                        it.next()
                        it.remove()
                    } else {
                        break
                    }
                }
            }
            return fetched
        }

        override fun onGetSize(): Long = mkvAdapter?.virtualLength ?: totalLength

        override fun onOpen(): Boolean = !closed.get()

        override fun onRead(buffer: ByteArray, bufferSize: Int): Int {
            if (closed.get()) return -1
            val adapter = mkvAdapter
            if (adapter != null) {
                return adapter.read(buffer, 0, bufferSize)
            }
            if (offset >= totalLength) return 0
            val gen = seekGen.get()

            val alignedStart = alignChunkStart(offset)
            val chunk = getOrFetchChunk(alignedStart, gen) ?: return -1
            val localPos = (offset - alignedStart).toInt()
            val available = chunk.size - localPos
            if (available <= 0) return -1
            val toCopy = minOf(bufferSize, available)
            System.arraycopy(chunk, localPos, buffer, 0, toCopy)
            offset += toCopy.toLong()
            return toCopy
        }

        private fun fetchChunkWithRetry(start: Long, end: Long, gen: Long): ByteArray? {
            val expectedLen = (end - start + 1L).toInt().coerceAtLeast(1)
            var attempt = 0
            while (true) {
                if (closed.get() || seekGen.get() != gen) return null
                val resp = openWithRedirects(resolvedUrl, headers, rangeHeader = "bytes=$start-$end")
                if (resp != null && (resp.statusCode == 206 || resp.statusCode == 200)) {
                    val body = try {
                        readUpTo(resp.connection.inputStream, expectedLen)
                    } catch (_: IOException) {
                        null
                    } finally {
                        resp.connection.disconnect()
                    }
                    if (body != null && body.size >= expectedLen) {
                        return body
                    }
                } else {
                    resp?.connection?.disconnect()
                }
                if (attempt >= RETRY_BACKOFF_MS.size) return null
                val delayMs = RETRY_BACKOFF_MS[attempt++]
                val steps = (delayMs / 50L).coerceAtLeast(1L)
                for (i in 0L until steps) {
                    if (closed.get() || seekGen.get() != gen) return null
                    try {
                        Thread.sleep(50L)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return null
                    }
                }
            }
        }

        override fun onSeek(offset: Long): Boolean {
            if (closed.get() || offset < 0L) return false
            val adapter = mkvAdapter
            if (adapter != null) {
                return adapter.seek(offset)
            }
            if (offset > totalLength) return false
            seekGen.incrementAndGet()
            this.offset = offset
            return true
        }

        override fun onClose() {
            closed.set(true)
            seekGen.incrementAndGet()
            synchronized(chunkCache) {
                chunkCache.clear()
            }
        }
    }

    private class ProgressiveHttpCallbackMedia(
        private val connection: HttpURLConnection,
        private val expectedLength: Long?
    ) : NonSeekableCallbackMedia() {
        private val closed = AtomicBoolean(false)
        private var input: InputStream? = null
        private var bytesRead: Long = 0L

        override fun onGetSize(): Long = expectedLength ?: -1L

        override fun onOpen(): Boolean = try {
            input = connection.inputStream
            true
        } catch (_: IOException) {
            connection.disconnect()
            false
        }

        override fun onRead(buffer: ByteArray, bufferSize: Int): Int {
            if (closed.get()) return -1
            val stream = input ?: return -1
            return try {
                val n = stream.read(buffer, 0, bufferSize)
                if (n < 0) {
                    val expected = expectedLength
                    if (expected != null && bytesRead < expected) {
                        -1
                    } else {
                        0
                    }
                } else {
                    bytesRead += n.toLong()
                    n
                }
            } catch (_: IOException) {
                -1
            }
        }

        override fun onClose() {
            closed.set(true)
            try { input?.close() } catch (_: IOException) { /* closing */ }
            connection.disconnect()
        }
    }
}
