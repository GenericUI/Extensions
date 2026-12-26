@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.concurrent.atomics.ExperimentalAtomicApi::class
)

package com.nexustools.genericui.ext.media.desktop.libvlc

import com.nexustools.genericui.ext.media.mkv.MatroskaInterleavingAdapter
import com.nexustools.genericui.ext.media.mkv.SeekableMediaByteSource
import com.nexustools.knode.api.KNodeHttpClientRequest
import com.nexustools.knode.api.KNodeHttpIncomingMessage
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.model.KNodeHttpRequestOptions
import com.nexustools.knode.modules.http.KNodeHttp
import com.nexustools.knode.modules.https.KNodeHttps
import com.nexustools.knode.nulllogger.NullLogger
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
import platform.posix.memcpy
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.TimeSource

private val httpSourceLogger = NullLogger("genericui:media:vlc-http")

/**
 * Native desktop `libvlc_media_new_callbacks` HTTP/HTTPS source backed by KNodeHttp / KNodeHttps.
 *
 * - Fast 256 KiB initial probe (`bytes=0-262143`) and discrete 2 MiB `Range` requests for
 *   seekable (`206 Partial Content`) servers so no idle endless TCP socket stays open across
 *   multi-hour pauses.
 * - Bounded backoff retry (`500ms, 1s, 2s, 4s`) on mid-stream truncation/socket error/timeout,
 *   returning `-1` (never fake `0` EOF) if retries exhaust.
 * - Progressive non-seekable mode (`200 OK`) with bounded `pause()`/`resume()` backpressure
 *   queue and per-read inactivity timeout (`READ_TIMEOUT_MS`).
 * - Playlist/adaptive URLs (`.m3u8`, `.m3u`, `.mpd`, `.pls`, `.xspf`, `.asx` or HLS/DASH MIME)
 *   pass through so the caller uses `libvlc_media_new_location`.
 *
 * Lifecycle mirrors [NativeVlcReadableBridge]: [markClosing] MUST be called before
 * `libvlc_media_player_stop`, and [dispose] MUST be called strictly AFTER `stop`,
 * `set_media(null)`, and `media_release`.
 */
internal class VlcHttpMediaSource private constructor(
    private val initialUrl: String,
    private val requestHeaders: Map<String, String> = emptyMap(),
    private val queueCapacityBytes: Int = DEFAULT_QUEUE_CAPACITY_BYTES
) {
    val sourceId: Long = nextSourceId.addAndFetch(1L)
    private val lockCond = NativeVlcMutexCond()

    @kotlin.concurrent.Volatile
    private var closing: Boolean = false

    @kotlin.concurrent.Volatile
    private var disposed: Boolean = false

    @kotlin.concurrent.Volatile
    private var seekGeneration: Long = 0L

    @kotlin.concurrent.Volatile
    private var isSeekable: Boolean = false

    @kotlin.concurrent.Volatile
    private var totalLength: Long = -1L

    @kotlin.concurrent.Volatile
    private var resolvedUrl: String = initialUrl

    @kotlin.concurrent.Volatile
    private var isAdaptivePlaylist: Boolean = false

    @kotlin.concurrent.Volatile
    var failedWithError: Boolean = false
        private set

    @kotlin.concurrent.Volatile
    var eofTruncated: Boolean = false
        private set

    @kotlin.concurrent.Volatile
    private var activeRequest: KNodeHttpClientRequest? = null

    private var activeWaitCond: NativeVlcMutexCond? = null

    private var currentOffset: Long = 0L
    private val chunkCache = LinkedHashMap<Long, ByteArray>(CHUNK_CACHE_SLOTS + 1, 0.75f)
    private val chunkLruOrder = ArrayList<Long>(CHUNK_CACHE_SLOTS + 1)
    private var mkvAdapter: MatroskaInterleavingAdapter? = null
    private val readScratchBuf = ByteArray(MAX_READ_COPY_BYTES)

    // Progressive (200 OK) state
    private val chunkQueue = ArrayDeque<ByteArray>()
    private var headChunkOffset: Int = 0
    private var queuedBytes: Int = 0
    private var pausedByBackpressure: Boolean = false
    private var progressiveBytesRead: Long = 0L
    private var progressiveContentLength: Long? = null
    private var progressiveEnded: Boolean = false
    private var progressiveError: Throwable? = null
    private var activeIncoming: KNodeHttpIncomingMessage? = null
    private var activeProgressiveBuffer: ResponseBodyBuffer? = null

    private var selfStableRef: StableRef<VlcHttpMediaSource>? = null

    val detectedAdaptiveOrPlaylist: Boolean
        get() = isAdaptivePlaylist

    fun createVlcMedia(vlcInstance: COpaquePointer?): COpaquePointer? {
        if (vlcInstance == null || closing || disposed) return null
        if (selfStableRef == null) {
            selfStableRef = StableRef.create(this)
        }
        val opaque = selfStableRef?.asCPointer() ?: return null
        return LibVlcBindings.libvlc_media_new_callbacks(
            instance = vlcInstance,
            openCb = vlcHttpOpenCb.reinterpret(),
            readCb = vlcHttpReadCb.reinterpret(),
            seekCb = vlcHttpSeekCb.reinterpret(),
            closeCb = vlcHttpCloseCb.reinterpret(),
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

        val openGen = seekGeneration
        val probeEnd = OPEN_PROBE_CHUNK_BYTES - 1L
        val probe = performHttpGet(initialUrl, rangeHeader = "bytes=0-$probeEnd")
            ?: return -1

        val statusCode = probe.statusCode
        val contentType = probe.header("content-type")
        if (isAdaptiveOrPlaylistContentType(contentType)) {
            isAdaptivePlaylist = true
            probe.closeQuietly()
            return -1
        }
        resolvedUrl = probe.finalUrl

        if (statusCode == 206) {
            val contentRange = probe.header("content-range")
            val total = parseContentRangeTotal(contentRange)
            if (total != null && total >= 0L) {
                val expectedProbeLen = minOf(OPEN_PROBE_CHUNK_BYTES, total)
                val initialBytes = readBodyWithTimeout(probe, READ_TIMEOUT_MS, expectedProbeLen, openGen)
                probe.closeQuietly()
                val bytes = if (initialBytes != null && initialBytes.size >= expectedProbeLen) {
                    initialBytes
                } else {
                    fetchRangeChunkWithRetry(0L, expectedProbeLen - 1L, openGen)
                }
                if (bytes == null) return -1
                lockCond.lock()
                isSeekable = true
                totalLength = total
                currentOffset = 0L
                chunkCache.clear()
                chunkLruOrder.clear()
                putCachedChunkLocked(0L, bytes)
                lockCond.unlock()
                val etag = probe.header("etag")
                val lastModified = probe.header("last-modified")
                val cacheKey = "$resolvedUrl:$total:${etag ?: lastModified ?: ""}"
                val byteSource = createByteSource(total, openGen, cacheKey)
                val adapter = MatroskaInterleavingAdapter.tryCreate(byteSource, bytes)
                if (closing || disposed) return -1
                if (adapter != null) {
                    lockCond.lock()
                    mkvAdapter = adapter
                    lockCond.unlock()
                    sizep?.pointed?.value = adapter.virtualLength.toULong()
                } else {
                    sizep?.pointed?.value = total.toULong()
                }
                return 0
            }
        }

        // If 416, retry once without Range header.
        val progressiveResp = if (statusCode == 416) {
            probe.closeQuietly()
            performHttpGet(resolvedUrl, rangeHeader = null) ?: return -1
        } else {
            probe
        }

        if (progressiveResp.statusCode !in 200..299) {
            progressiveResp.closeQuietly()
            return -1
        }

        val lenHeader = progressiveResp.header("content-length")?.trim()?.toLongOrNull()
        lockCond.lock()
        isSeekable = false
        totalLength = lenHeader ?: -1L
        progressiveContentLength = lenHeader
        progressiveBytesRead = 0L
        progressiveEnded = false
        progressiveError = null
        pausedByBackpressure = false
        activeIncoming = progressiveResp.message
        activeProgressiveBuffer = progressiveResp.bodyBuffer
        lockCond.unlock()

        sizep?.pointed?.value = if (lenHeader != null && lenHeader >= 0L) {
            lenHeader.toULong()
        } else {
            ULong.MAX_VALUE
        }
        attachProgressiveListeners(progressiveResp)
        return 0
    }

    internal fun handleRead(buf: CPointer<ByteVar>?, len: ULong): Long {
        if (buf == null || len == 0uL) return 0L
        if (closing || disposed) return -1L

        return if (isSeekable) {
            handleSeekableRead(buf, len)
        } else {
            handleProgressiveRead(buf, len)
        }
    }

    private fun handleSeekableRead(buf: CPointer<ByteVar>, len: ULong): Long {
        val adapter = mkvAdapter
        if (adapter != null) {
            val toRead = minOf(len, MAX_READ_COPY_BYTES.toULong()).toInt()
            val n = adapter.read(readScratchBuf, 0, toRead)
            if (n < 0) {
                if (!closing && !disposed) {
                    failedWithError = true
                    eofTruncated = true
                }
                return -1L
            }
            if (n > 0) {
                readScratchBuf.usePinned { pinned ->
                    memcpy(buf, pinned.addressOf(0), n.toULong())
                }
            }
            return n.toLong()
        }

        val total = totalLength
        if (total < 0L) return -1L

        lockCond.lock()
        val offset = currentOffset
        val gen = seekGeneration
        lockCond.unlock()

        if (offset >= total) return 0L

        val alignedStart = alignChunkStart(offset)
        val cached = getCachedChunk(alignedStart)
        if (cached != null) {
            val localPos = (offset - alignedStart).toInt()
            if (localPos in 0 until cached.size) {
                val available = cached.size - localPos
                val toCopy = minOf(len, available.toULong(), MAX_READ_COPY_BYTES.toULong()).toInt()
                cached.usePinned { pinned ->
                    memcpy(buf, pinned.addressOf(localPos), toCopy.toULong())
                }
                lockCond.lock()
                if (seekGeneration == gen && !closing) {
                    currentOffset = offset + toCopy.toLong()
                }
                lockCond.unlock()
                return toCopy.toLong()
            }
        }

        // Fetch aligned 2 MiB Range chunk with bounded exponential backoff retries.
        val chunkEnd = minOf(alignedStart + CHUNK_SIZE_BYTES - 1L, total - 1L)
        val fetched = fetchRangeChunkWithRetry(alignedStart, chunkEnd, gen)
        if (fetched == null) {
            if (!closing && !disposed && seekGeneration == gen) {
                failedWithError = true
                eofTruncated = true
            }
            return -1L
        }

        if (closing || disposed) return -1L
        putCachedChunk(alignedStart, fetched)
        val localPos = (offset - alignedStart).toInt().coerceIn(0, fetched.size)
        val available = fetched.size - localPos
        val toCopy = minOf(len, available.toULong(), MAX_READ_COPY_BYTES.toULong()).toInt()
        if (toCopy > 0) {
            fetched.usePinned { pinned ->
                memcpy(buf, pinned.addressOf(localPos), toCopy.toULong())
            }
        }
        lockCond.lock()
        if (seekGeneration == gen && !closing) {
            currentOffset = offset + toCopy.toLong()
        }
        lockCond.unlock()
        return toCopy.toLong()
    }

    private fun alignChunkStart(offset: Long): Long = offset and (CHUNK_SIZE_BYTES - 1L).inv()

    private fun getCachedChunk(alignedStart: Long): ByteArray? {
        lockCond.lock()
        try {
            val bytes = chunkCache[alignedStart] ?: return null
            chunkLruOrder.remove(alignedStart)
            chunkLruOrder.add(alignedStart)
            return bytes
        } finally {
            lockCond.unlock()
        }
    }

    private fun putCachedChunk(alignedStart: Long, bytes: ByteArray) {
        lockCond.lock()
        try {
            putCachedChunkLocked(alignedStart, bytes)
        } finally {
            lockCond.unlock()
        }
    }

    private fun putCachedChunkLocked(alignedStart: Long, bytes: ByteArray) {
        if (bytes.isEmpty()) return
        chunkCache[alignedStart] = bytes
        chunkLruOrder.remove(alignedStart)
        chunkLruOrder.add(alignedStart)
        while (chunkLruOrder.size > CHUNK_CACHE_SLOTS) {
            val evicted = chunkLruOrder.removeAt(0)
            chunkCache.remove(evicted)
        }
    }

    private fun createByteSource(total: Long, gen: Long, sourceCacheKey: String): SeekableMediaByteSource =
        object : SeekableMediaByteSource {
            override val totalLength: Long = total

            override val cacheKey: String = sourceCacheKey

            override fun readAt(offset: Long, maxBytes: Int): ByteArray? {
                if (closing || disposed || offset < 0L || offset >= total || maxBytes <= 0) return null
                val alignedStart = alignChunkStart(offset)
                val cached = getCachedChunk(alignedStart)
                val chunk = if (cached != null && (offset - alignedStart) < cached.size) {
                    cached
                } else {
                    val endOffset = minOf(alignedStart + CHUNK_SIZE_BYTES - 1L, total - 1L)
                    val fetched = fetchRangeChunkWithRetry(alignedStart, endOffset, gen) ?: return null
                    putCachedChunk(alignedStart, fetched)
                    fetched
                }
                val localPos = (offset - alignedStart).toInt()
                if (localPos !in 0 until chunk.size) return null
                val copyLen = minOf(maxBytes, chunk.size - localPos)
                return chunk.copyOfRange(localPos, localPos + copyLen)
            }

            override fun probeAt(offset: Long, maxBytes: Int): ByteArray? {
                if (closing || disposed || offset < 0L || offset >= total || maxBytes <= 0) return null
                val alignedStart = alignChunkStart(offset)
                val cached = getCachedChunk(alignedStart)
                if (cached != null && (offset - alignedStart) < cached.size) {
                    val localPos = (offset - alignedStart).toInt()
                    val copyLen = minOf(maxBytes, cached.size - localPos)
                    return cached.copyOfRange(localPos, localPos + copyLen)
                }
                val endOffset = minOf(offset + maxBytes.toLong() - 1L, total - 1L)
                return fetchRangeChunkWithRetry(offset, endOffset, gen)
            }

            override fun probeRanges(ranges: List<Pair<Long, Int>>): List<ByteArray?> {
                if (ranges.isEmpty()) return emptyList()
                val results = arrayOfNulls<ByteArray?>(ranges.size)
                val uncachedIndices = ArrayList<Int>(ranges.size)
                for (idx in ranges.indices) {
                    if (closing || disposed || seekGeneration != gen) return results.toList()
                    val (offset, maxBytes) = ranges[idx]
                    if (offset < 0L || offset >= total || maxBytes <= 0) continue
                    val alignedStart = alignChunkStart(offset)
                    val cached = getCachedChunk(alignedStart)
                    if (cached != null && (offset - alignedStart) < cached.size) {
                        val localPos = (offset - alignedStart).toInt()
                        val copyLen = minOf(maxBytes, cached.size - localPos)
                        results[idx] = cached.copyOfRange(localPos, localPos + copyLen)
                    } else {
                        uncachedIndices.add(idx)
                    }
                }
                var cursor = 0
                while (cursor < uncachedIndices.size && !closing && !disposed && seekGeneration == gen) {
                    val batchEnd = minOf(cursor + MAX_CONCURRENT_PROBES, uncachedIndices.size)
                    val batch = uncachedIndices.subList(cursor, batchEnd)
                    val batchResults = fetchProbeBatch(batch, ranges, total, gen)
                    for (bi in batch.indices) {
                        val origIdx = batch[bi]
                        val bytes = batchResults[bi]
                        if (bytes != null) {
                            results[origIdx] = bytes
                        } else if (!closing && !disposed && seekGeneration == gen) {
                            val (off, len) = ranges[origIdx]
                            val endOffset = minOf(off + len.toLong() - 1L, total - 1L)
                            results[origIdx] = fetchRangeChunkWithRetry(off, endOffset, gen)
                        }
                    }
                    cursor = batchEnd
                }
                return results.toList()
            }

            override fun isCancelled(): Boolean = closing || disposed
        }

    private fun fetchProbeBatch(
        batchIndices: List<Int>,
        allRanges: List<Pair<Long, Int>>,
        total: Long,
        gen: Long
    ): Array<ByteArray?> {
        val count = batchIndices.size
        val out = arrayOfNulls<ByteArray?>(count)
        if (count == 0 || closing || disposed || seekGeneration != gen) return out

        val cond = NativeVlcMutexCond()
        var completed = 0
        val doneFlags = BooleanArray(count)
        val activeReqs = arrayOfNulls<KNodeHttpClientRequest?>(count)
        val activeBufs = arrayOfNulls<ResponseBodyBuffer?>(count)

        fun markSlotDone(slot: Int, bytes: ByteArray?) {
            cond.lock()
            if (!doneFlags[slot]) {
                doneFlags[slot] = true
                out[slot] = bytes
                completed++
                if (completed >= count) {
                    cond.broadcast()
                }
            }
            cond.unlock()
        }

        lockCond.lock()
        activeWaitCond = cond
        lockCond.unlock()

        for (slot in 0 until count) {
            if (closing || disposed || seekGeneration != gen) {
                markSlotDone(slot, null)
                continue
            }
            val (startOffset, maxBytes) = allRanges[batchIndices[slot]]
            val endOffset = minOf(startOffset + maxBytes.toLong() - 1L, total - 1L)
            val expectedLen = (endOffset - startOffset + 1L).toInt().coerceAtLeast(1)
            val isHttps = resolvedUrl.startsWith("https://", ignoreCase = true)
            val headers = LinkedHashMap<String, String>(requestHeaders.size + 1)
            headers.putAll(requestHeaders)
            headers["Range"] = "bytes=$startOffset-$endOffset"
            val options = KNodeHttpRequestOptions(
                method = "GET",
                headers = headers,
                timeoutMs = CONNECT_TIMEOUT_MS
            )
            val onResponse: (KNodeHttpIncomingMessage) -> Unit = { res ->
                val status = res.statusCode ?: 0
                if (status != 206 && !(status == 200 && startOffset == 0L)) {
                    res.close().catchError { /* expected on rejected probe */ }
                    markSlotDone(slot, null)
                } else {
                    val buf = ResponseBodyBuffer(res)
                    activeBufs[slot] = buf
                    val chunks = ArrayList<ByteArray>(2)
                    var totalBytes = 0
                    buf.attachStreamingConsumer(
                        onChunk = { b ->
                            if (b.isNotEmpty()) {
                                chunks.add(b)
                                totalBytes += b.size
                            }
                        },
                        onEnd = {
                            val combined = if (totalBytes <= 0) {
                                null
                            } else {
                                val outLen = minOf(totalBytes, expectedLen)
                                val arr = ByteArray(outLen)
                                var wp = 0
                                for (c in chunks) {
                                    val copyLen = minOf(c.size, outLen - wp)
                                    if (copyLen <= 0) break
                                    c.copyInto(arr, wp, 0, copyLen)
                                    wp += copyLen
                                }
                                arr
                            }
                            buf.dispose()
                            res.close().catchError { /* expected on close */ }
                            markSlotDone(slot, combined)
                        },
                        onError = {
                            buf.dispose()
                            res.close().catchError { /* expected on error */ }
                            markSlotDone(slot, null)
                        }
                    )
                }
            }
            val req = try {
                if (isHttps) {
                    KNodeHttps.request(
                        resolvedUrl,
                        com.nexustools.knode.model.KNodeHttpsRequestOptions(http = options),
                        onResponse
                    )
                } else {
                    KNodeHttp.request(resolvedUrl, options, onResponse)
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                markSlotDone(slot, null)
                continue
            }
            activeReqs[slot] = req
            req.onError { markSlotDone(slot, null) }
            req.onTimeout {
                try {
                    req.abort()
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    if (t is Error) throw t
                    httpSourceLogger.debug("Ignoring probe batch timeout abort error: ${t.message ?: t}")
                }
                markSlotDone(slot, null)
            }
            req.end().catchError { /* expected on abort */ }
        }

        val startMark = TimeSource.Monotonic.markNow()
        cond.lock()
        while (completed < count && !closing && !disposed && seekGeneration == gen) {
            val remainingMs = READ_TIMEOUT_MS - startMark.elapsedNow().inWholeMilliseconds
            if (remainingMs <= 0L) break
            cond.waitTimed(remainingMs)
        }
        cond.unlock()

        lockCond.lock()
        if (activeWaitCond === cond) activeWaitCond = null
        lockCond.unlock()

        for (slot in 0 until count) {
            activeBufs[slot]?.dispose()
            if (!doneFlags[slot]) {
                try {
                    activeReqs[slot]?.abort()
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    if (t is Error) throw t
                    httpSourceLogger.debug("Ignoring probe batch abort error: ${t.message ?: t}")
                }
            }
        }
        return out
    }

    private fun fetchRangeChunkWithRetry(startOffset: Long, endOffset: Long, gen: Long): ByteArray? {
        val expectedLen = (endOffset - startOffset + 1L).toInt().coerceAtLeast(1)
        var attempt = 0
        while (true) {
            if (closing || disposed || seekGeneration != gen) return null
            val resp = performHttpGet(resolvedUrl, rangeHeader = "bytes=$startOffset-$endOffset")
            if (resp != null && (resp.statusCode == 206 || (resp.statusCode == 200 && startOffset == 0L))) {
                val body = readBodyWithTimeout(resp, READ_TIMEOUT_MS, expectedLen.toLong(), gen)
                resp.closeQuietly()
                if (body != null && body.size >= expectedLen) {
                    return body
                }
            } else {
                resp?.closeQuietly()
            }
            if (attempt >= RETRY_BACKOFF_MS.size) {
                return null
            }
            val delayMs = RETRY_BACKOFF_MS[attempt++]
            if (!sleepInterruptible(delayMs, gen)) {
                return null
            }
        }
    }

    private fun handleProgressiveRead(buf: CPointer<ByteVar>, len: ULong): Long {
        var shouldResume = false
        var deadlineMark = TimeSource.Monotonic.markNow()
        lockCond.lock()
        while (!closing && !disposed && chunkQueue.isEmpty() && !progressiveEnded && progressiveError == null) {
            val elapsedMs = deadlineMark.elapsedNow().inWholeMilliseconds
            val remainingMs = READ_TIMEOUT_MS - elapsedMs
            if (remainingMs <= 0L) {
                failedWithError = true
                eofTruncated = true
                lockCond.unlock()
                abortActiveRequest()
                return -1L
            }
            val signaled = lockCond.waitTimed(remainingMs)
            if (!signaled && chunkQueue.isEmpty() && !progressiveEnded && progressiveError == null && !closing && !disposed) {
                failedWithError = true
                eofTruncated = true
                lockCond.unlock()
                abortActiveRequest()
                return -1L
            }
            deadlineMark = TimeSource.Monotonic.markNow()
        }
        if (closing || disposed) {
            lockCond.unlock()
            return -1L
        }
        if (chunkQueue.isEmpty()) {
            val expectedLen = progressiveContentLength
            val readSoFar = progressiveBytesRead
            val truncated = expectedLen != null && readSoFar < expectedLen
            val hasErr = progressiveError != null || truncated
            if (truncated) {
                eofTruncated = true
            }
            if (hasErr && !closing && !disposed) {
                failedWithError = true
            }
            lockCond.unlock()
            return if (hasErr) -1L else 0L
        }
        val head = chunkQueue.first()
        val maxRead = minOf(len, (head.size - headChunkOffset).toULong(), MAX_READ_COPY_BYTES.toULong()).toInt()
        val copyOffset = headChunkOffset
        headChunkOffset += maxRead
        progressiveBytesRead += maxRead.toLong()
        if (headChunkOffset >= head.size) {
            chunkQueue.removeFirst()
            queuedBytes = (queuedBytes - head.size).coerceAtLeast(0)
            headChunkOffset = 0
        }
        if (pausedByBackpressure && queuedBytes <= queueCapacityBytes / 2) {
            pausedByBackpressure = false
            shouldResume = true
        }
        val incoming = activeIncoming
        lockCond.unlock()

        if (maxRead > 0) {
            head.usePinned { pinned ->
                memcpy(buf, pinned.addressOf(copyOffset), maxRead.toULong())
            }
        }
        if (shouldResume && incoming != null) {
            try {
                incoming.resume()
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                httpSourceLogger.debug("Ignoring incoming resume error: ${t.message ?: t}")
            }
        }
        return maxRead.toLong()
    }

    internal fun handleSeek(offset: ULong): Int {
        if (!isSeekable || closing || disposed) return -1
        val target = offset.toLong()
        val adapter = mkvAdapter
        if (adapter != null) {
            return if (adapter.seek(target)) 0 else -1
        }
        if (totalLength >= 0L && target > totalLength) return -1
        val waitCond: NativeVlcMutexCond?
        lockCond.lock()
        try {
            seekGeneration += 1L
            currentOffset = target
            waitCond = activeWaitCond
            lockCond.broadcast()
        } finally {
            lockCond.unlock()
        }
        wakeExternalWaitCond(waitCond)
        abortActiveRequest()
        return 0
    }

    internal fun handleClose() {
        val waitCond: NativeVlcMutexCond?
        val incoming: KNodeHttpIncomingMessage?
        val progBuf: ResponseBodyBuffer?
        lockCond.lock()
        try {
            waitCond = activeWaitCond
            incoming = activeIncoming
            activeIncoming = null
            progBuf = activeProgressiveBuffer
            activeProgressiveBuffer = null
            chunkQueue.clear()
            headChunkOffset = 0
            queuedBytes = 0
            pausedByBackpressure = false
            lockCond.broadcast()
        } finally {
            lockCond.unlock()
        }
        wakeExternalWaitCond(waitCond)
        progBuf?.dispose()
        incoming?.close()?.catchError { /* expected on close */ }
        abortActiveRequest()
    }

    fun markClosing() {
        val waitCond: NativeVlcMutexCond?
        val incoming: KNodeHttpIncomingMessage?
        val progBuf: ResponseBodyBuffer?
        lockCond.lock()
        try {
            closing = true
            seekGeneration += 1L
            waitCond = activeWaitCond
            incoming = activeIncoming
            progBuf = activeProgressiveBuffer
            activeProgressiveBuffer = null
            lockCond.broadcast()
        } finally {
            lockCond.unlock()
        }
        wakeExternalWaitCond(waitCond)
        progBuf?.dispose()
        incoming?.close()?.catchError { /* expected on close */ }
        abortActiveRequest()
    }

    fun dispose() {
        markClosing()
        val progBuf: ResponseBodyBuffer?
        lockCond.lock()
        if (disposed) {
            lockCond.unlock()
            return
        }
        disposed = true
        val ref = selfStableRef
        selfStableRef = null
        progBuf = activeProgressiveBuffer
        activeProgressiveBuffer = null
        mkvAdapter = null
        chunkCache.clear()
        chunkLruOrder.clear()
        chunkQueue.clear()
        queuedBytes = 0
        pausedByBackpressure = false
        lockCond.unlock()
        progBuf?.dispose()
        ref?.dispose()
    }

    private fun wakeExternalWaitCond(cond: NativeVlcMutexCond?) {
        if (cond == null) return
        cond.lock()
        try {
            cond.broadcast()
        } finally {
            cond.unlock()
        }
    }

    private fun attachProgressiveListeners(resp: HttpProbeResponse) {
        val msg = resp.message
        resp.bodyBuffer.attachStreamingConsumer(
            onChunk = { bytes ->
                if (bytes.isEmpty()) return@attachStreamingConsumer
                var shouldPause = false
                lockCond.lock()
                if (!closing && !disposed) {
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
                    try {
                        msg.pause()
                    } catch (t: Throwable) {
                        if (t is CancellationException) throw t
                        if (t is Error) throw t
                        httpSourceLogger.debug("Ignoring incoming pause error: ${t.message ?: t}")
                    }
                }
            },
            onEnd = {
                lockCond.lock()
                progressiveEnded = true
                lockCond.broadcast()
                lockCond.unlock()
            },
            onError = { err ->
                lockCond.lock()
                progressiveError = err
                progressiveEnded = true
                lockCond.broadcast()
                lockCond.unlock()
            }
        )
    }

    private fun abortActiveRequest() {
        val req: KNodeHttpClientRequest?
        lockCond.lock()
        try {
            req = activeRequest
            activeRequest = null
        } finally {
            lockCond.unlock()
        }
        if (req != null) {
            try {
                req.abort()
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                httpSourceLogger.debug("Ignoring request abort error: ${t.message ?: t}")
            }
        }
    }

    private fun performHttpGet(url: String, rangeHeader: String?): HttpProbeResponse? {
        var currentUrl = url
        var redirects = 0
        while (redirects <= MAX_REDIRECTS && !closing && !disposed) {
            val isHttps = currentUrl.startsWith("https://", ignoreCase = true)
            val headers = LinkedHashMap<String, String>(requestHeaders.size + 1)
            headers.putAll(requestHeaders)
            if (rangeHeader != null) {
                headers["Range"] = rangeHeader
            }

            val doneCond = NativeVlcMutexCond()
            var requestSettled = false
            var responseMsg: KNodeHttpIncomingMessage? = null
            var requestErr: Throwable? = null
            var gotResponse = false

            val options = KNodeHttpRequestOptions(
                method = "GET",
                headers = headers,
                timeoutMs = CONNECT_TIMEOUT_MS
            )
            var capturedBodyBuffer: ResponseBodyBuffer? = null
            val req = try {
                if (isHttps) {
                    KNodeHttps.request(currentUrl, com.nexustools.knode.model.KNodeHttpsRequestOptions(http = options)) { res ->
                        var accepted = false
                        doneCond.lock()
                        if (!requestSettled) {
                            capturedBodyBuffer = ResponseBodyBuffer(res)
                            responseMsg = res
                            gotResponse = true
                            accepted = true
                            doneCond.broadcast()
                        }
                        doneCond.unlock()
                        if (!accepted) {
                            res.close().catchError { /* expected on late response */ }
                        }
                    }
                } else {
                    KNodeHttp.request(currentUrl, options) { res ->
                        var accepted = false
                        doneCond.lock()
                        if (!requestSettled) {
                            capturedBodyBuffer = ResponseBodyBuffer(res)
                            responseMsg = res
                            gotResponse = true
                            accepted = true
                            doneCond.broadcast()
                        }
                        doneCond.unlock()
                        if (!accepted) {
                            res.close().catchError { /* expected on late response */ }
                        }
                    }
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                httpSourceLogger.debug("HTTP request failed for $currentUrl: ${t.message ?: t}")
                return null
            }

            lockCond.lock()
            activeRequest = req
            activeWaitCond = doneCond
            lockCond.unlock()

            val errorDisposable = req.onError { err ->
                doneCond.lock()
                if (!requestSettled) {
                    requestErr = err
                    gotResponse = true
                    doneCond.broadcast()
                }
                doneCond.unlock()
            }
            val timeoutDisposable = req.onTimeout {
                var shouldAbort = false
                doneCond.lock()
                if (!requestSettled) {
                    requestErr = RuntimeException("HTTP connect timeout after ${CONNECT_TIMEOUT_MS}ms")
                    gotResponse = true
                    shouldAbort = true
                    doneCond.broadcast()
                }
                doneCond.unlock()
                if (shouldAbort) {
                    try {
                        req.abort()
                    } catch (t: Throwable) {
                        if (t is CancellationException) throw t
                        if (t is Error) throw t
                        httpSourceLogger.debug("Ignoring timeout abort error: ${t.message ?: t}")
                    }
                }
            }
            req.end().catchError { /* expected on abort/close */ }

            val startMark = TimeSource.Monotonic.markNow()
            doneCond.lock()
            while (!gotResponse && !closing && !disposed) {
                val remainingMs = CONNECT_TIMEOUT_MS - startMark.elapsedNow().inWholeMilliseconds
                if (remainingMs <= 0L) break
                doneCond.waitTimed(remainingMs)
            }
            requestSettled = true
            doneCond.unlock()

            errorDisposable.dispose()
            timeoutDisposable.dispose()
            req.onError { /* swallow post-settle late errors */ }

            lockCond.lock()
            if (activeWaitCond === doneCond) activeWaitCond = null
            if (activeRequest === req) activeRequest = null
            lockCond.unlock()

            val msg = responseMsg
            val bodyBuf = capturedBodyBuffer
            if (closing || disposed || requestErr != null || msg == null || bodyBuf == null) {
                bodyBuf?.dispose()
                try {
                    req.abort()
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    if (t is Error) throw t
                    httpSourceLogger.debug("Ignoring request abort cleanup error: ${t.message ?: t}")
                }
                return null
            }

            val status = msg.statusCode ?: 0
            if (status in REDIRECT_CODES && redirects < MAX_REDIRECTS) {
                val loc = msg.headers.entries.firstOrNull { it.key.equals("location", ignoreCase = true) }?.value
                if (!loc.isNullOrBlank()) {
                    bodyBuf.dispose()
                    try {
                        msg.close().catchError { /* expected on close */ }
                    } catch (t: Throwable) {
                        if (t is CancellationException) throw t
                        if (t is Error) throw t
                        httpSourceLogger.debug("Ignoring redirect message close error: ${t.message ?: t}")
                    }
                    currentUrl = resolveRedirectUrl(currentUrl, loc.trim())
                    redirects++
                    continue
                }
            }
            return HttpProbeResponse(
                statusCode = status,
                finalUrl = currentUrl,
                message = msg,
                request = req,
                bodyBuffer = bodyBuf
            )
        }
        return null
    }

    private fun readBodyWithTimeout(
        resp: HttpProbeResponse,
        timeoutMs: Long,
        maxBytes: Long,
        gen: Long
    ): ByteArray? {
        val bodyBuf = resp.bodyBuffer
        val waitCond = bodyBuf.cond

        lockCond.lock()
        activeWaitCond = waitCond
        lockCond.unlock()

        val result = bodyBuf.readUpTo(
            maxBytes = maxBytes,
            timeoutMs = timeoutMs,
            isCancelled = { closing || disposed || seekGeneration != gen }
        )

        lockCond.lock()
        if (activeWaitCond === waitCond) activeWaitCond = null
        lockCond.unlock()

        return result
    }

    private fun sleepInterruptible(delayMs: Long, gen: Long): Boolean {
        val steps = (delayMs / 50L).coerceAtLeast(1L)
        for (i in 0L until steps) {
            if (closing || disposed || seekGeneration != gen) return false
            platform.posix.usleep(50_000u)
        }
        return !closing && !disposed && seekGeneration == gen
    }

    private class ResponseBodyBuffer(private val message: KNodeHttpIncomingMessage) {
        val cond = NativeVlcMutexCond()
        private val disposed = AtomicBoolean(false)
        private val chunks = ArrayDeque<ByteArray>()
        private var totalBytes: Long = 0L
        private var ended: Boolean = false
        private var failed: Boolean = false
        private var errorRef: Throwable? = null
        private var streamOnChunk: ((ByteArray) -> Unit)? = null
        private var streamOnEnd: (() -> Unit)? = null
        private var streamOnError: ((Throwable) -> Unit)? = null
        private var lastDataMark = TimeSource.Monotonic.markNow()
        private val disposables = ArrayList<KNodeDisposable>(4)

        init {
            disposables.add(message.onData { buf ->
                val b = buf.toByteArray()
                if (b.isNotEmpty() && !disposed.load()) {
                    var forwardChunk: ((ByteArray) -> Unit)? = null
                    cond.lock()
                    if (!disposed.load()) {
                        val consumer = streamOnChunk
                        if (consumer != null) {
                            lastDataMark = TimeSource.Monotonic.markNow()
                            forwardChunk = consumer
                        } else {
                            chunks.addLast(b)
                            totalBytes += b.size.toLong()
                            lastDataMark = TimeSource.Monotonic.markNow()
                            cond.broadcast()
                        }
                    }
                    cond.unlock()
                    forwardChunk?.invoke(b)
                }
            })
            disposables.add(message.onEnd {
                if (!disposed.load()) {
                    var forwardEnd: (() -> Unit)? = null
                    cond.lock()
                    if (!disposed.load()) {
                        val wasEnded = ended
                        ended = true
                        if (!wasEnded) {
                            forwardEnd = streamOnEnd
                        }
                        cond.broadcast()
                    }
                    cond.unlock()
                    forwardEnd?.invoke()
                }
            })
            disposables.add(message.onClose {
                if (!disposed.load()) {
                    var forwardEnd: (() -> Unit)? = null
                    cond.lock()
                    if (!disposed.load()) {
                        val wasEnded = ended
                        ended = true
                        if (!wasEnded) {
                            forwardEnd = streamOnEnd
                        }
                        cond.broadcast()
                    }
                    cond.unlock()
                    forwardEnd?.invoke()
                }
            })
            disposables.add(message.onError { err ->
                if (!disposed.load()) {
                    var forwardError: ((Throwable) -> Unit)? = null
                    cond.lock()
                    if (!disposed.load()) {
                        val wasFailed = failed
                        failed = true
                        ended = true
                        errorRef = err
                        if (!wasFailed) {
                            forwardError = streamOnError
                        }
                        cond.broadcast()
                    }
                    cond.unlock()
                    forwardError?.invoke(err)
                }
            })
        }

        fun attachStreamingConsumer(
            onChunk: (ByteArray) -> Unit,
            onEnd: () -> Unit,
            onError: (Throwable) -> Unit
        ) {
            if (disposed.load()) return
            val drained = ArrayList<ByteArray>()
            val alreadyEnded: Boolean
            val alreadyFailed: Boolean
            val savedError: Throwable?
            cond.lock()
            if (disposed.load()) {
                cond.unlock()
                return
            }
            while (chunks.isNotEmpty()) {
                drained.add(chunks.removeFirst())
            }
            totalBytes = 0L
            alreadyEnded = ended
            alreadyFailed = failed
            savedError = errorRef
            streamOnChunk = onChunk
            streamOnEnd = onEnd
            streamOnError = onError
            cond.unlock()

            for (chunk in drained) {
                onChunk(chunk)
            }
            if (alreadyFailed) {
                onError(savedError ?: RuntimeException("HTTP response stream failed"))
            } else if (alreadyEnded) {
                onEnd()
            }
        }

        fun readUpTo(maxBytes: Long, timeoutMs: Long, isCancelled: () -> Boolean): ByteArray? {
            if (disposed.load()) return null
            cond.lock()
            try {
                while (totalBytes < maxBytes && !ended && !failed && !isCancelled() && !disposed.load()) {
                    val remainingMs = timeoutMs - lastDataMark.elapsedNow().inWholeMilliseconds
                    if (remainingMs <= 0L) {
                        failed = true
                        break
                    }
                    val signaled = cond.waitTimed(remainingMs)
                    if (!signaled && totalBytes < maxBytes && !ended) {
                        if (timeoutMs - lastDataMark.elapsedNow().inWholeMilliseconds <= 0L) {
                            failed = true
                            break
                        }
                    }
                }
                if (failed || isCancelled() || disposed.load()) return null
                val outLen = minOf(totalBytes, maxBytes).toInt()
                val out = ByteArray(outLen)
                var pos = 0
                for (chunk in chunks) {
                    val copyLen = minOf(chunk.size, outLen - pos)
                    if (copyLen <= 0) break
                    chunk.copyInto(out, destinationOffset = pos, startIndex = 0, endIndex = copyLen)
                    pos += copyLen
                }
                return out
            } finally {
                cond.unlock()
            }
        }

        fun dispose() {
            if (!disposed.compareAndSet(false, true)) return
            for (d in disposables) {
                d.dispose()
            }
            message.onError { /* swallow post-dispose late errors */ }
            cond.lock()
            chunks.clear()
            totalBytes = 0L
            cond.broadcast()
            cond.unlock()
        }
    }

    private class HttpProbeResponse(
        val statusCode: Int,
        val finalUrl: String,
        val message: KNodeHttpIncomingMessage,
        private val request: KNodeHttpClientRequest,
        val bodyBuffer: ResponseBodyBuffer
    ) {
        fun header(name: String): String? =
            message.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

        fun closeQuietly() {
            bodyBuffer.dispose()
            try {
                message.close().catchError { /* expected on close */ }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                httpSourceLogger.debug("Ignoring response message close error: ${t.message ?: t}")
            }
            if (!message.complete) {
                try {
                    request.abort()
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    if (t is Error) throw t
                    httpSourceLogger.debug("Ignoring request abort error: ${t.message ?: t}")
                }
            }
        }
    }

    companion object {
        const val OPEN_PROBE_CHUNK_BYTES: Long = 256L * 1024L
        const val CHUNK_SIZE_BYTES: Long = 2L * 1024L * 1024L
        private const val CHUNK_CACHE_SLOTS: Int = 8
        private const val MAX_CONCURRENT_PROBES: Int = 8
        const val CONNECT_TIMEOUT_MS: Long = 10_000L
        const val READ_TIMEOUT_MS: Long = 15_000L
        private const val MAX_REDIRECTS: Int = 5
        private const val DEFAULT_QUEUE_CAPACITY_BYTES: Int = 2 * 1024 * 1024
        private const val MAX_READ_COPY_BYTES: Int = 65_536
        private val RETRY_BACKOFF_MS = longArrayOf(500L, 1_000L, 2_000L, 4_000L)
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private val EMPTY_BYTES = ByteArray(0)
        private val nextSourceId = AtomicLong(0L)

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

        private fun resolveRedirectUrl(baseUrl: String, location: String): String {
            if (location.startsWith("http://", ignoreCase = true) ||
                location.startsWith("https://", ignoreCase = true)
            ) {
                return location
            }
            val schemeEnd = baseUrl.indexOf("://")
            if (schemeEnd < 0) return location
            val hostStart = schemeEnd + 3
            val pathStart = baseUrl.indexOf('/', hostStart)
            val origin = if (pathStart >= 0) baseUrl.substring(0, pathStart) else baseUrl
            return if (location.startsWith('/')) {
                origin + location
            } else {
                val baseDir = baseUrl.substringBeforeLast('/')
                "$baseDir/$location"
            }
        }

        fun create(
            url: String,
            headers: Map<String, String> = emptyMap()
        ): VlcHttpMediaSource? {
            if (!shouldUseCallbackMedia(url)) return null
            return VlcHttpMediaSource(initialUrl = url, requestHeaders = headers)
        }
    }
}

private val vlcHttpOpenCb = staticCFunction { opaque: COpaquePointer?, datap: CPointer<COpaquePointerVar>?, sizep: CPointer<ULongVar>? ->
    if (opaque == null) return@staticCFunction -1
    val source = opaque.asStableRef<VlcHttpMediaSource>().get()
    source.handleOpen(datap, sizep, opaque)
}

private val vlcHttpReadCb = staticCFunction { opaque: COpaquePointer?, buf: CPointer<ByteVar>?, len: ULong ->
    if (opaque == null) return@staticCFunction -1L
    val source = opaque.asStableRef<VlcHttpMediaSource>().get()
    source.handleRead(buf, len)
}

private val vlcHttpSeekCb = staticCFunction { opaque: COpaquePointer?, offset: ULong ->
    if (opaque == null) return@staticCFunction -1
    val source = opaque.asStableRef<VlcHttpMediaSource>().get()
    source.handleSeek(offset)
}

private val vlcHttpCloseCb = staticCFunction { opaque: COpaquePointer? ->
    if (opaque == null) return@staticCFunction
    val source = opaque.asStableRef<VlcHttpMediaSource>().get()
    source.handleClose()
}
