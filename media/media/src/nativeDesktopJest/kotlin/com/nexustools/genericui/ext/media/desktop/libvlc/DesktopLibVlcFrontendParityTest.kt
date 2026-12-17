@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlinx.coroutines.DelicateCoroutinesApi::class,
    kotlinx.coroutines.ExperimentalCoroutinesApi::class
)

package com.nexustools.genericui.ext.media.desktop.libvlc

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.AudioFftSize
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.desktop.DesktopVlcMediaExtensionProvider
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.modules.http.KNodeHttp
import com.nexustools.knode.modules.http.KNodeHttpModuleProvider
import com.nexustools.knode.runtime.KNodeModuleId
import com.nexustools.knode.runtime.KNodeModuleRegistry
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.usleep

private fun resolveTestMp4Path(): String {
    val candidates = listOf(
        "test.mp4",
        "extensions/media/media/test.mp4",
        "../extensions/media/media/test.mp4",
        "../../extensions/media/media/test.mp4",
        "../../../extensions/media/media/test.mp4",
        "extensions\\media\\media\\test.mp4",
        "..\\..\\test.mp4",
        "..\\..\\..\\test.mp4",
        "../test.mp4",
        "../../test.mp4",
        "../../../test.mp4"
    )
    for (candidate in candidates) {
        val fp = fopen(candidate, "rb")
        if (fp != null) {
            fclose(fp)
            return candidate
        }
    }
    return "extensions/media/media/test.mp4"
}

private fun readAllFileBytes(path: String): ByteArray {
    val fp = fopen(path, "rb") ?: throw AssertionError("Cannot open $path")
    try {
        fseek(fp, 0, SEEK_END)
        val size = ftell(fp).toInt()
        fseek(fp, 0, SEEK_SET)
        val out = ByteArray(size)
        var offset = 0
        out.usePinned { pinned ->
            while (offset < size) {
                val read = fread(pinned.addressOf(offset), 1u, (size - offset).toULong(), fp).toInt()
                if (read <= 0) break
                offset += read
            }
        }
        return if (offset == size) out else out.copyOf(offset)
    } finally {
        fclose(fp)
    }
}

private fun ebmlIdBytes(id: Long): ByteArray {
    var count = 1
    while (count < 4 && (id ushr (8 * count)) != 0L) count++
    return ByteArray(count) { idx -> ((id ushr (8 * (count - 1 - idx))) and 0xFFL).toByte() }
}

private fun ebmlVintBytes(size: Int): ByteArray {
    for (width in 1..4) {
        val max = (1 shl (7 * width)) - 2
        if (size <= max) {
            val encoded = size.toLong() or (1L shl (7 * width))
            return ByteArray(width) { idx -> ((encoded ushr (8 * (width - 1 - idx))) and 0xFFL).toByte() }
        }
    }
    error("EBML size too large: $size")
}

private fun ebmlElem(id: Long, payload: ByteArray): ByteArray = ebmlIdBytes(id) + ebmlVintBytes(payload.size) + payload

private fun ebmlUIntElem(id: Long, value: Long): ByteArray {
    val body = if (value == 0L) {
        byteArrayOf(0)
    } else {
        val list = mutableListOf<Byte>()
        var rem = value
        while (rem > 0L) {
            list.add(0, (rem and 0xFFL).toByte())
            rem = rem ushr 8
        }
        list.toByteArray()
    }
    return ebmlElem(id, body)
}

private fun ebmlUInt32Be(id: Long, value: Long): ByteArray = ebmlElem(
    id,
    byteArrayOf(
        ((value ushr 24) and 0xFFL).toByte(),
        ((value ushr 16) and 0xFFL).toByte(),
        ((value ushr 8) and 0xFFL).toByte(),
        (value and 0xFFL).toByte()
    )
)

private fun ebmlFloat32Elem(id: Long, value: Float): ByteArray {
    val bits = value.toRawBits()
    return ebmlElem(
        id,
        byteArrayOf(
            ((bits ushr 24) and 0xFF).toByte(),
            ((bits ushr 16) and 0xFF).toByte(),
            ((bits ushr 8) and 0xFF).toByte(),
            (bits and 0xFF).toByte()
        )
    )
}

private data class SyntheticMkvBundle(
    val fullFile: ByteArray,
    val headerPrefix: ByteArray,
    val clusters: List<ByteArray>
)

private fun buildTwoTrackVideoOnlyCuesMkv(
    clusterCount: Int = 45,
    voidPadBytesPerCluster: Int = 400_000
): SyntheticMkvBundle {
    val header = ebmlElem(
        0x1A45DFA3L,
        ebmlElem(0x4282L, "matroska".encodeToByteArray()) +
            ebmlUIntElem(0x4287L, 4L) +
            ebmlUIntElem(0x4285L, 2L)
    )
    val durationMs = (clusterCount * 2000).toFloat()
    val info = ebmlElem(0x1549A966L, ebmlUIntElem(0x2AD7B1L, 1_000_000L) + ebmlFloat32Elem(0x4489L, durationMs))

    // BI_RGB 16x16 24bpp BITMAPINFOHEADER (40 bytes LE) + solid pixel frame (768 bytes)
    val bmpHdr = ByteArray(40)
    fun putInt32Le(buf: ByteArray, off: Int, v: Int) {
        buf[off] = (v and 0xFF).toByte()
        buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
        buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
        buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
    putInt32Le(bmpHdr, 0, 40)
    putInt32Le(bmpHdr, 4, 16)
    putInt32Le(bmpHdr, 8, 16)
    bmpHdr[12] = 1; bmpHdr[14] = 24
    putInt32Le(bmpHdr, 20, 16 * 16 * 3)
    val vidFrame = ByteArray(16 * 16 * 3) { 0x60.toByte() }
    val audFrame = ByteArray(16_000) { 0x00 }
    val voidPad = if (voidPadBytesPerCluster > 0) ebmlElem(0xECL, ByteArray(voidPadBytesPerCluster)) else ByteArray(0)

    val t1 = ebmlElem(
        0xAEL,
        ebmlUIntElem(0xD7L, 1L) +
            ebmlUIntElem(0x73C5L, 1L) +
            ebmlUIntElem(0x83L, 1L) +
            ebmlElem(0x86L, "V_MS/VFW/FOURCC".encodeToByteArray()) +
            ebmlElem(0x63A2L, bmpHdr) +
            ebmlElem(0xE0L, ebmlUIntElem(0xB0L, 16L) + ebmlUIntElem(0xBAL, 16L))
    )
    val t2 = ebmlElem(
        0xAEL,
        ebmlUIntElem(0xD7L, 2L) +
            ebmlUIntElem(0x73C5L, 2L) +
            ebmlUIntElem(0x83L, 2L) +
            ebmlElem(0x86L, "A_PCM/INT/LIT".encodeToByteArray()) +
            ebmlElem(
                0xE1L,
                ebmlFloat32Elem(0xB5L, 8000f) +
                    ebmlUIntElem(0x9FL, 1L) +
                    ebmlUIntElem(0x6264L, 16L)
            )
    )
    val tracks = ebmlElem(0x1654AE6BL, t1 + t2)

    fun makeSeekHead(infoPos: Long, tracksPos: Long, cuesPos: Long): ByteArray {
        fun se(idBytes: ByteArray, pos: Long) =
            ebmlElem(0x4DBBL, ebmlElem(0x53ABL, idBytes) + ebmlUInt32Be(0x53ACL, pos))
        return ebmlElem(
            0x114D9B74L,
            se(ebmlIdBytes(0x1549A966L), infoPos) +
                se(ebmlIdBytes(0x1654AE6BL), tracksPos) +
                se(ebmlIdBytes(0x1C53BB6BL), cuesPos)
        )
    }

    val templateClusters = ArrayList<ByteArray>(clusterCount)
    for (ci in 0 until clusterCount) {
        val tc = (ci * 2000).toLong()
        val sb1a = ebmlElem(0xA3L, byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte()) + vidFrame)
        val sb2a = ebmlElem(0xA3L, byteArrayOf(0x82.toByte(), 0x00, 0x00, 0x80.toByte()) + audFrame)
        val sb1b = ebmlElem(0xA3L, byteArrayOf(0x81.toByte(), 0x03, 0xE8.toByte(), 0x80.toByte()) + vidFrame)
        val sb2b = ebmlElem(0xA3L, byteArrayOf(0x82.toByte(), 0x03, 0xE8.toByte(), 0x80.toByte()) + audFrame)
        templateClusters.add(ebmlElem(0x1F43B675L, ebmlUIntElem(0xE7L, tc) + sb1a + sb2a + sb1b + sb2b + voidPad))
    }

    val sh0 = makeSeekHead(0L, 0L, 0L)
    val infoPos = sh0.size.toLong()
    val tracksPos = infoPos + info.size
    var cursor = tracksPos + tracks.size
    val cuePoints = mutableListOf<ByteArray>()
    for (ci in 0 until clusterCount) {
        val cPos = cursor
        val tc = (ci * 2000).toLong()
        // Intentionally index ONLY Track 1 in Cues (Track 2 Audio has no Cues, matching real mkvmerge files).
        cuePoints.add(
            ebmlElem(
                0xBBL,
                ebmlUIntElem(0xB3L, tc) +
                    ebmlElem(0xB7L, ebmlUIntElem(0xF7L, 1L) + ebmlUIntElem(0xF1L, cPos))
            )
        )
        cursor += templateClusters[ci].size
    }
    val cuesPos = cursor
    val shFinal = makeSeekHead(infoPos, tracksPos, cuesPos)
    val cuesBytes = ebmlElem(0x1C53BB6BL, cuePoints.fold(ByteArray(0)) { acc, b -> acc + b })
    val totalSegBodySize = shFinal.size + info.size + tracks.size +
        templateClusters.sumOf { it.size } + cuesBytes.size
    val segHeader = ebmlIdBytes(0x18538067L) + ebmlVintBytes(totalSegBodySize)
    val full = ByteArray(header.size + segHeader.size + totalSegBodySize)
    var pos = 0
    fun append(b: ByteArray) { b.copyInto(full, pos); pos += b.size }
    append(header); append(segHeader); append(shFinal); append(info); append(tracks)
    for (c in templateClusters) append(c)
    append(cuesBytes)
    val prefixSize = header.size + segHeader.size + shFinal.size + info.size + tracks.size
    return SyntheticMkvBundle(
        fullFile = full,
        headerPrefix = full.copyOfRange(0, prefixSize),
        clusters = templateClusters
    )
}

private fun buildLiveStreamingMkv(clusterCount: Int = 35): SyntheticMkvBundle {
    val header = ebmlElem(
        0x1A45DFA3L,
        ebmlElem(0x4282L, "matroska".encodeToByteArray()) +
            ebmlUIntElem(0x4287L, 4L) +
            ebmlUIntElem(0x4285L, 2L)
    )
    // Streaming MKV: Info has TimecodeScale only (no Duration), unknown Segment size, no SeekHead/Cues.
    val info = ebmlElem(0x1549A966L, ebmlUIntElem(0x2AD7B1L, 1_000_000L))
    val bmpHdr = ByteArray(40)
    fun putInt32Le(buf: ByteArray, off: Int, v: Int) {
        buf[off] = (v and 0xFF).toByte()
        buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
        buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
        buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
    putInt32Le(bmpHdr, 0, 40)
    putInt32Le(bmpHdr, 4, 16)
    putInt32Le(bmpHdr, 8, 16)
    bmpHdr[12] = 1; bmpHdr[14] = 24
    putInt32Le(bmpHdr, 20, 16 * 16 * 3)
    val vidFrame = ByteArray(16 * 16 * 3) { 0x60.toByte() }
    val audFrame = ByteArray(16_000) { 0x00 }
    val t1 = ebmlElem(
        0xAEL,
        ebmlUIntElem(0xD7L, 1L) +
            ebmlUIntElem(0x73C5L, 1L) +
            ebmlUIntElem(0x83L, 1L) +
            ebmlElem(0x86L, "V_MS/VFW/FOURCC".encodeToByteArray()) +
            ebmlElem(0x63A2L, bmpHdr) +
            ebmlElem(0xE0L, ebmlUIntElem(0xB0L, 16L) + ebmlUIntElem(0xBAL, 16L))
    )
    val t2 = ebmlElem(
        0xAEL,
        ebmlUIntElem(0xD7L, 2L) +
            ebmlUIntElem(0x73C5L, 2L) +
            ebmlUIntElem(0x83L, 2L) +
            ebmlElem(0x86L, "A_PCM/INT/LIT".encodeToByteArray()) +
            ebmlElem(
                0xE1L,
                ebmlFloat32Elem(0xB5L, 8000f) +
                    ebmlUIntElem(0x9FL, 1L) +
                    ebmlUIntElem(0x6264L, 16L)
            )
    )
    val tracks = ebmlElem(0x1654AE6BL, t1 + t2)
    val segHdr = ebmlIdBytes(0x18538067L) + byteArrayOf(
        0x01, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()
    )
    val prefix = header + segHdr + info + tracks
    val clusters = (0 until clusterCount).map { ci ->
        val tc = (ci * 1000).toLong()
        val sb1 = ebmlElem(0xA3L, byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte()) + vidFrame)
        val sb2 = ebmlElem(0xA3L, byteArrayOf(0x82.toByte(), 0x00, 0x00, 0x80.toByte()) + audFrame)
        ebmlElem(0x1F43B675L, ebmlUIntElem(0xE7L, tc) + sb1 + sb2)
    }
    return SyntheticMkvBundle(
        fullFile = ByteArray(0),
        headerPrefix = prefix,
        clusters = clusters
    )
}

private fun fireDesktopVlcRawEvent(
    dispatch: (kotlinx.cinterop.COpaquePointer?) -> Unit,
    type: Int,
    longArg: Long = 0L,
    floatArg: Float = 0f
) {
    memScoped {
        val buf = allocArray<ByteVar>(32)
        buf.reinterpret<IntVar>().pointed.value = type
        when (type) {
            LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED ->
                (buf + 16)!!.reinterpret<LongVar>().pointed.value = longArg
            LibVlcBindings.EVENT_MEDIA_PLAYER_BUFFERING,
            LibVlcBindings.EVENT_MEDIA_PLAYER_POSITION_CHANGED ->
                (buf + 16)!!.reinterpret<FloatVar>().pointed.value = floatArg
        }
        dispatch(buf)
    }
}

private fun withLoopbackRangeHttpServer(
    payload: ByteArray,
    urlPath: String = "/video.mp4",
    contentType: String = "video/mp4",
    unseekableChunks: List<ByteArray>? = null,
    chunkDelayMs: Long = 60L,
    onRequest: ((rangeHeader: String?) -> Unit)? = null,
    block: (url: String) -> Unit
) {
    val wasHttpLoaded = KNode.isModuleLoaded(KNodeModuleId.HTTP)
    if (!wasHttpLoaded) {
        KNodeModuleRegistry.registerProvider(KNodeHttpModuleProvider)
    }
    val dispatcher = newSingleThreadContext("LibVlcRangeHttpTest")
    val scope = CoroutineScope(dispatcher + SupervisorJob())
    val readyPort = CompletableDeferred<Int>()
    var loopRef: KNodeEventLoop? = null
    var serverRef: com.nexustools.knode.api.KNodeHttpServer? = null

    scope.launch {
        val loop = KNodeEventLoop.current()
        loopRef = loop
        val server = KNodeHttp.createServer { req, res ->
            var clientClosed = false
            req.onError { clientClosed = true }
            res.onError { clientClosed = true }
            res.onClose { clientClosed = true }
            req.onData {}
            req.onEnd {
                if (clientClosed || res.isDisposed) return@onEnd
                try {
                    val rangeHeader = req.headers["range"]
                    onRequest?.invoke(rangeHeader)
                    res.setHeader("Content-Type", contentType)
                    if (unseekableChunks != null) {
                        res.statusCode = 200
                        var idx = 0
                        fun pushNext() {
                            if (clientClosed || res.isDisposed) return
                            if (idx >= unseekableChunks.size) {
                                res.end().catchError { }
                                return
                            }
                            val chunk = unseekableChunks[idx++]
                            res.write(KNodeBuffer.from(chunk))
                            loop.setTimeout(chunkDelayMs) { pushNext() }
                        }
                        pushNext()
                        return@onEnd
                    }
                    res.setHeader("Accept-Ranges", "bytes")
                    if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                        val spec = rangeHeader.removePrefix("bytes=").substringBefore(',').trim()
                        val startStr = spec.substringBefore('-')
                        val endStr = spec.substringAfter('-', "")
                        val start = startStr.toIntOrNull()?.coerceIn(0, (payload.size - 1).coerceAtLeast(0)) ?: 0
                        val end = endStr.toIntOrNull()?.coerceIn(start, (payload.size - 1).coerceAtLeast(start))
                            ?: (payload.size - 1).coerceAtLeast(start)
                        val len = (end - start + 1).coerceAtLeast(0)
                        res.statusCode = 206
                        res.setHeader("Content-Range", "bytes $start-$end/${payload.size}")
                        res.setHeader("Content-Length", len.toString())
                        if (!clientClosed && !res.isDisposed) {
                            if (req.method.equals("HEAD", ignoreCase = true)) {
                                res.end().catchError { }
                            } else if (len <= 262_144) {
                                res.end(KNodeBuffer.from(payload.copyOfRange(start, end + 1))).catchError { }
                            } else {
                                var offset = start
                                val limit = end + 1
                                val chunkSize = 262_144
                                fun writeNextSlice() {
                                    if (clientClosed || res.isDisposed) return
                                    if (offset >= limit) {
                                        res.end().catchError { }
                                        return
                                    }
                                    val nextEnd = minOf(offset + chunkSize, limit)
                                    res.write(KNodeBuffer.from(payload.copyOfRange(offset, nextEnd)))
                                    offset = nextEnd
                                    loop.setImmediate { writeNextSlice() }
                                }
                                writeNextSlice()
                            }
                        }
                    } else {
                        res.statusCode = 200
                        res.setHeader("Content-Length", payload.size.toString())
                        if (!clientClosed && !res.isDisposed) {
                            if (req.method.equals("HEAD", ignoreCase = true)) {
                                res.end().catchError { }
                            } else if (payload.size <= 262_144) {
                                res.end(KNodeBuffer.from(payload)).catchError { }
                            } else {
                                var offset = 0
                                val chunkSize = 262_144
                                fun writeNextWholeSlice() {
                                    if (clientClosed || res.isDisposed) return
                                    if (offset >= payload.size) {
                                        res.end().catchError { }
                                        return
                                    }
                                    val nextEnd = minOf(offset + chunkSize, payload.size)
                                    res.write(KNodeBuffer.from(payload.copyOfRange(offset, nextEnd)))
                                    offset = nextEnd
                                    loop.setImmediate { writeNextWholeSlice() }
                                }
                                writeNextWholeSlice()
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }
        }
        serverRef = server
        loop.withCurrent {
            server.listen(0, "127.0.0.1") {
                readyPort.complete(server.address()!!.port)
            }
            server.onError { err ->
                if (!readyPort.isCompleted) {
                    readyPort.completeExceptionally(err)
                }
            }
        }
        loop.run()
    }

    try {
        val port = runBlocking {
            withTimeoutOrNull(3_000L) { readyPort.await() }
        } ?: throw AssertionError("Timed out starting loopback HTTP Range test server")
        block("http://127.0.0.1:$port$urlPath")
    } finally {
        val loop = loopRef
        val server = serverRef
        if (loop != null) {
            loop.setImmediate {
                server?.close()?.catchError { }
                loop.stop()
            }
        }
        usleep(40_000u)
        scope.cancel()
        dispatcher.close()
        if (!wasHttpLoaded) {
            KNodeModuleRegistry.clear()
        }
    }
}

/**
 * Cross-platform (`macosArm64`, `linuxArm64` via OrbStack/XQuartz, `mingwX64` via Wine)
 * verification of the pure event-driven VLC frontend architecture:
 * `:start-paused` preload, play/pause/resume/stop lifecycle, static-frame continuity (no false
 * freeze-watchdog resets), [VideoResizeMode] switching, [AudioAnalyzer], and offscreen capture.
 */
@JestSuite
val desktopLibVlcFrontendParitySuite: JestSuiteNode = jestSuite("DesktopLibVlcFrontendParityTest") {
    afterEach {
        MediaExtension.resetProvidersForTest()
    }

    it("testEventDrivenLifecycleWithStartPausedPauseResumeAndStopRestart") {
        DesktopVlcMediaExtensionProvider.install("Desktop")
        val path = resolveTestMp4Path()
        val widget = DesktopNativeWidget("Desktop", "libvlc-video")
        val impl = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "Desktop")
        try {
            var readyEvents = 0
            var pauseEvents = 0
            var playEvents = 0
            impl.setOnMediaReady { readyEvents++ }
            impl.setOnPlayingStateChanged { playing ->
                if (playing) playEvents++ else pauseEvents++
            }
            impl.setMuted(true)
            impl.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))

            var tries = 0
            while (tries < 120 && !impl.isMediaReady()) {
                usleep(25_000u)
                impl.tickVBlank()
                tries++
            }
            expect(impl.isMediaReady()).toBe(true)
            expect(impl.isPlaying()).toBe(false)
            expect(readyEvents >= 1).toBe(true)

            // Play from paused preload
            impl.play()
            expect(impl.isPlaying()).toBe(true)
            tries = 0
            while (tries < 120 && playEvents == 0) {
                usleep(25_000u)
                impl.tickVBlank()
                tries++
            }
            expect(playEvents >= 1).toBe(true)
            expect(impl.isPlaying()).toBe(true)

            // Pause & resume without audio/video watchdog disruption
            impl.pause()
            expect(impl.isPlaying()).toBe(false)
            usleep(120_000u)
            impl.play()
            expect(impl.isPlaying()).toBe(true)
            usleep(120_000u)

            // Stop & restart without :start-paused re-triggering
            impl.stop()
            expect(impl.isPlaying()).toBe(false)
            expect(impl.getCurrentTimeSeconds()).toEqual(0.0)
            val swapsBeforeRestart = impl.frameSwapCounter
            impl.play()
            tries = 0
            while (tries < 120 && impl.frameSwapCounter <= swapsBeforeRestart) {
                usleep(25_000u)
                impl.tickVBlank()
                tries++
            }
            if (LibVlcBindings.isAvailable) {
                expect(impl.frameSwapCounter > swapsBeforeRestart).toBe(true)
            }
            expect(impl.isPlaying()).toBe(true)
        } finally {
            impl.dispose()
        }
    }

    it("testPlaybackRemainsContinuousWithoutWatchdogResetsAndSupportsResizeAndOffscreenCapture") {
        DesktopVlcMediaExtensionProvider.install("Desktop")
        val path = resolveTestMp4Path()
        val widget = DesktopNativeWidget("Desktop", "libvlc-video")
        val impl = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "Desktop")
        val analyzer = AudioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_1024))
        try {
            var errorCount = 0
            impl.setOnError { errorCount++ }
            impl.enableOffscreenFrameCapture(true)
            impl.attachAudioAnalyzer(analyzer)
            impl.setMuted(true)
            impl.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            impl.play()

            var tries = 0
            while (tries < 120 && impl.frameSwapCounter < 4L) {
                usleep(25_000u)
                impl.tickVBlank()
                tries++
            }
            expect(errorCount).toEqual(0)
            if (LibVlcBindings.isAvailable) {
                expect(impl.frameSwapCounter >= 4L).toBe(true)
                val frame = impl.copyLatestVideoFrame()
                expect(frame).toBeNotNull()
                expect(frame!!.width > 0 && frame.height > 0).toBe(true)
                expect(frame.pixelFormat).toEqual(PixelFormat.RGBA_8888)
                expect(frame.bytes.size).toEqual(frame.width * frame.height * 4)
            }

            for (mode in listOf(VideoResizeMode.FILL, VideoResizeMode.STRETCH, VideoResizeMode.FIT)) {
                impl.setResizeMode(mode)
                usleep(40_000u)
            }
            expect(impl.isPlaying()).toBe(true)
            expect(errorCount).toEqual(0)
        } finally {
            impl.dispose()
            analyzer.dispose()
        }
    }

    it("testRemoteHttpRangeResumeHoldsSeekBarrierAndSupportsPausedPreloadSeek") {
        DesktopVlcMediaExtensionProvider.install("Desktop")
        val bytes = readAllFileBytes(resolveTestMp4Path())
        withLoopbackRangeHttpServer(bytes) { url ->
            val widget = DesktopNativeWidget("Desktop", "libvlc-video")
            val impl = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "Desktop")
            try {
                val emittedTimes = mutableListOf<Double>()
                impl.setOnTimeUpdate { emittedTimes.add(it) }
                impl.setMuted(true)

                // 1. Direct remote resume at 2.5s must never report < 1.5s during deferred initial seek.
                impl.setSource(url, MediaSourceOptions(seekOffsetSeconds = 2.5))
                if (impl.getCurrentTimeSeconds() < 2.4) {
                    throw AssertionError("Expected initial barrier >= 2.4s, got ${impl.getCurrentTimeSeconds()}")
                }
                impl.play()

                var tries = 0
                while (tries < 140 && impl.frameSwapCounter < 2L) {
                    val cur = impl.getCurrentTimeSeconds()
                    if (cur < 1.5) {
                        throw AssertionError("Barrier regressed during play wait at try=$tries: cur=$cur emitted=$emittedTimes")
                    }
                    usleep(25_000u)
                    impl.tickVBlank()
                    tries++
                }
                if (emittedTimes.any { it < 1.5 }) {
                    throw AssertionError("Pre-seek < 1.5s timeUpdate leaked in Flow 1: emitted=$emittedTimes")
                }
                if (LibVlcBindings.isAvailable) {
                    val cur1 = impl.getCurrentTimeSeconds()
                    if (cur1 < 2.0) {
                        throw AssertionError("Flow 1 expected >= 2.0s after play wait (tries=$tries frames=${impl.frameSwapCounter}), got $cur1 emitted=$emittedTimes")
                    }
                    val firstAudio = impl.getAudioTracks().firstOrNull()?.id
                    if (firstAudio != null) {
                        expect(impl.selectAudioTrack(firstAudio)).toBe(true)
                    }
                }

                // 2. Paused (:start-paused) remote load at 2.0s followed by play() preserves position.
                impl.stop()
                emittedTimes.clear()
                impl.setPreloadMode(MediaPreloadMode.AUTO)
                impl.setSource(url, MediaSourceOptions(seekOffsetSeconds = 2.0))
                if (impl.getCurrentTimeSeconds() < 1.9) {
                    throw AssertionError("Expected paused initial barrier >= 1.9s, got ${impl.getCurrentTimeSeconds()}")
                }

                tries = 0
                while (tries < 120 && !impl.isMediaReady()) {
                    val curP = impl.getCurrentTimeSeconds()
                    if (curP < 1.9) {
                        throw AssertionError("Paused barrier regressed at try=$tries: cur=$curP emitted=$emittedTimes")
                    }
                    usleep(25_000u)
                    impl.tickVBlank()
                    tries++
                }
                val swapsBeforePlay2 = impl.frameSwapCounter
                impl.play()
                tries = 0
                while (tries < 140 && impl.frameSwapCounter <= swapsBeforePlay2 + 1L && emittedTimes.isEmpty()) {
                    if (impl.getCurrentTimeSeconds() < 1.2) {
                        throw AssertionError("Flow 2 barrier regressed at try=$tries: cur=${impl.getCurrentTimeSeconds()} emitted=$emittedTimes")
                    }
                    usleep(25_000u)
                    impl.tickVBlank()
                    tries++
                }
                if (emittedTimes.any { it < 1.2 }) {
                    throw AssertionError("Pre-seek < 1.2s timeUpdate leaked in Flow 2: emitted=$emittedTimes")
                }
            } finally {
                impl.dispose()
            }
        }
    }

    it("testExtensionlessHttpMkvVideoOnlyCuesSeeksInBoundedRangeRequests") {
        DesktopVlcMediaExtensionProvider.install("Desktop")
        val bundle = buildTwoTrackVideoOnlyCuesMkv(clusterCount = 45, voidPadBytesPerCluster = 400_000)
        val requests = mutableListOf<String?>()
        withLoopbackRangeHttpServer(
            payload = bundle.fullFile,
            urlPath = "/v1/stream/show/1/5",
            contentType = "video/x-matroska",
            onRequest = { rng -> requests.add(rng) }
        ) { url ->
            val widget = DesktopNativeWidget("Desktop", "libvlc-video")
            val impl = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "Desktop")
            try {
                var ended = false
                val emittedTimes = mutableListOf<Double>()
                impl.setOnEnded { ended = true }
                impl.setOnTimeUpdate { emittedTimes.add(it) }
                impl.setMuted(true)
                impl.setSource(url, MediaSourceOptions(seekOffsetSeconds = 60.0))
                impl.play()

                var tries = 0
                while (tries < 200 && emittedTimes.none { it >= 52.0 }) {
                    usleep(25_000u)
                    impl.tickVBlank()
                    tries++
                }
                if (LibVlcBindings.isAvailable) {
                    if (ended) {
                        throw AssertionError("Expected ended=false before initial MKV Cues seek settled: cur=${impl.getCurrentTimeSeconds()} reqs=${requests.size} emitted=$emittedTimes")
                    }
                    if (impl.getCurrentTimeSeconds() < 52.0) {
                        throw AssertionError("Expected initial MKV Cues seek >= 52.0s, got ${impl.getCurrentTimeSeconds()} reqs=${requests.size} ($requests) emitted=$emittedTimes")
                    }
                    if (requests.size > 38) {
                        throw AssertionError("Expected <= 38 HTTP Range requests on initial stock-libmkv MKV Cues seek, got ${requests.size}: $requests")
                    }

                    val reqCountBeforeMidSeek = requests.size
                    impl.seekTo(20.0)
                    tries = 0
                    while (tries < 160 && emittedTimes.none { it in 15.0..30.0 }) {
                        usleep(25_000u)
                        impl.tickVBlank()
                        tries++
                    }
                    if (ended) {
                        throw AssertionError("Expected ended=false after MKV Cues mid-seek: cur=${impl.getCurrentTimeSeconds()} emitted=$emittedTimes")
                    }
                    val midSeekReqs = requests.size - reqCountBeforeMidSeek
                    if (midSeekReqs > 20) {
                        throw AssertionError("Expected <= 20 HTTP Range requests on MKV Cues mid-seek, got $midSeekReqs: ${requests.drop(reqCountBeforeMidSeek)}")
                    }
                }
            } finally {
                impl.dispose()
            }
        }
    }

    it("testUnseekableHttpStreamNeverMutesAndEmitsTimeUpdates") {
        DesktopVlcMediaExtensionProvider.install("Desktop")
        val liveMkv = buildLiveStreamingMkv(clusterCount = 35)
        val chunks = listOf(liveMkv.headerPrefix + liveMkv.clusters[0] + liveMkv.clusters[1]) +
            liveMkv.clusters.drop(2)
        withLoopbackRangeHttpServer(
            payload = ByteArray(0),
            urlPath = "/live.mkv",
            contentType = "video/x-matroska",
            unseekableChunks = chunks,
            chunkDelayMs = 100L
        ) { url ->
            val widget = DesktopNativeWidget("Desktop", "libvlc-video")
            val impl = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "Desktop")
            try {
                val emittedTimes = mutableListOf<Double>()
                impl.setOnTimeUpdate { emittedTimes.add(it) }
                impl.setMuted(false)
                // buildLiveStreamingMkv(35) spans 0s..34s, so use an in-range :start-time offset.
                impl.setSource(url, MediaSourceOptions(seekOffsetSeconds = 2.0))
                impl.play()

                var tries = 0
                while (tries < 200 && emittedTimes.isEmpty()) {
                    usleep(25_000u)
                    impl.tickVBlank()
                    tries++
                }
                if (LibVlcBindings.isAvailable) {
                    expect(impl.appliedInstanceArgsForTest.contains("--deinterlace=-1")).toBe(true)
                    expect(impl.appliedInstanceArgsForTest.contains("--deinterlace=1")).toBe(false)
                    expect(impl.isPlaying()).toBe(true)
                    expect(impl.isMuted()).toBe(false)
                    expect(impl.audioMutedForTest() != true).toBe(true)
                    expect(emittedTimes.isNotEmpty()).toBe(true)
                }
            } finally {
                impl.dispose()
            }
        }
    }

    it("testRemoteResumeUsesStartTimeAndNeverMutes") {
        DesktopVlcMediaExtensionProvider.install("Desktop")
        val bytes = readAllFileBytes(resolveTestMp4Path())
        withLoopbackRangeHttpServer(bytes) { url ->
            val widget = DesktopNativeWidget("Desktop", "libvlc-video")
            val impl = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "Desktop")
            try {
                val emittedTimes = mutableListOf<Double>()
                impl.setOnTimeUpdate { emittedTimes.add(it) }
                impl.setMuted(false)
                impl.setSource(url, MediaSourceOptions(seekOffsetSeconds = 2.0))
                impl.play()

                var tries = 0
                while (tries < 200 && emittedTimes.none { it >= 1.5 }) {
                    usleep(25_000u)
                    impl.tickVBlank()
                    tries++
                }
                if (LibVlcBindings.isAvailable) {
                    expect(impl.appliedInstanceArgsForTest.contains("--deinterlace=-1")).toBe(true)
                    expect(impl.appliedInstanceArgsForTest.contains("--deinterlace=1")).toBe(false)
                    expect(impl.isPlaying()).toBe(true)
                    expect(impl.isMuted()).toBe(false)
                    expect(impl.audioMutedForTest() != true).toBe(true)
                    expect(emittedTimes.any { it >= 1.5 }).toBe(true)
                }
            } finally {
                impl.dispose()
            }
        }
    }

    it("testGenerationFenceDropsStaleEventsWhenDisarmedOrMismatchedDuringSetSourceSwitch") {
        DesktopVlcMediaExtensionProvider.install("Desktop")
        val path = resolveTestMp4Path()

        fun fireRawEvent(
            dispatch: (kotlinx.cinterop.COpaquePointer?) -> Unit,
            type: Int,
            longArg: Long = 0L,
            floatArg: Float = 0f
        ) {
            memScoped {
                val buf = allocArray<ByteVar>(32)
                buf.reinterpret<IntVar>().pointed.value = type
                when (type) {
                    LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED ->
                        (buf + 16)!!.reinterpret<LongVar>().pointed.value = longArg
                    LibVlcBindings.EVENT_MEDIA_PLAYER_POSITION_CHANGED ->
                        (buf + 16)!!.reinterpret<FloatVar>().pointed.value = floatArg
                }
                dispatch(buf)
            }
        }

        // 1. DesktopLibVlcVideoPlayerImpl
        val widget = DesktopNativeWidget("Desktop", "libvlc-video-fence")
        val video = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "Desktop")
        try {
            val emittedTimes = mutableListOf<Double>()
            val playingStates = mutableListOf<Boolean>()
            var endedCount = 0
            video.setOnTimeUpdate { emittedTimes.add(it) }
            video.setOnPlayingStateChanged { playingStates.add(it) }
            video.setOnEnded { endedCount++ }
            video.setMuted(true)

            // Disarmed (workerArmedGeneration == 0L) before any setSource must drop stale events.
            expect(video.armedGenerationForTest()).toEqual(0L)
            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED, longArg = 42_000L)
            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_POSITION_CHANGED, floatArg = 0.85f)
            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_STOPPED)
            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_END_REACHED)
            video.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            expect(video.getCurrentTimeSeconds()).toEqual(0.0)
            expect(emittedTimes.isEmpty()).toBe(true)
            expect(endedCount).toEqual(0)
            expect(playingStates.isEmpty()).toBe(true)

            // Load + play source 1, then block worker and switch to source 2 at seekOffset = 0.0.
            video.setSource(path, MediaSourceOptions(seekOffsetSeconds = 2.0))
            video.flushCommandQueueForTest()
            video.play()
            video.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            if (LibVlcBindings.isAvailable) {
                expect(video.armedGenerationForTest()).toEqual(video.sessionGenerationForTest())
            }

            emittedTimes.clear()
            playingStates.clear()
            endedCount = 0

            val gate = CompletableDeferred<Unit>()
            val entered = video.blockWorkerForTest(gate)
            runBlocking { withTimeoutOrNull(2_000L) { entered.await() } }

            video.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            // sessionGeneration has advanced while workerArmedGeneration still belongs to the old source.
            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED, longArg = 42_000L)
            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_POSITION_CHANGED, floatArg = 0.85f)
            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_STOPPED)
            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_END_REACHED)

            gate.complete(Unit)
            video.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()

            expect(endedCount).toEqual(0)
            expect(playingStates.none { !it }).toBe(true)
            expect(emittedTimes.none { it >= 2.0 }).toBe(true)
            expect(video.getCurrentTimeSeconds() < 2.0).toBe(true)

            // stop() disarms workerArmedGeneration = 0L and drops subsequent stale events.
            video.stop()
            video.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            expect(video.armedGenerationForTest()).toEqual(0L)
            emittedTimes.clear()
            playingStates.clear()
            endedCount = 0

            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED, longArg = 33_000L)
            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_POSITION_CHANGED, floatArg = 0.75f)
            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_STOPPED)
            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_END_REACHED)
            video.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()

            expect(video.getCurrentTimeSeconds()).toEqual(0.0)
            expect(emittedTimes.isEmpty()).toBe(true)
            expect(endedCount).toEqual(0)
            expect(playingStates.isEmpty()).toBe(true)
        } finally {
            video.dispose()
        }

        // 2. DesktopLibVlcAudioPlayerImpl
        val audio = DesktopLibVlcAudioPlayerImpl()
        try {
            val emittedTimes = mutableListOf<Double>()
            val playingStates = mutableListOf<Boolean>()
            var endedCount = 0
            audio.setOnTimeUpdate { emittedTimes.add(it) }
            audio.setOnPlayingStateChanged { playingStates.add(it) }
            audio.setOnEnded { endedCount++ }
            audio.setVolume(0.0f)

            expect(audio.armedGenerationForTest()).toEqual(0L)
            fireRawEvent(audio::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED, longArg = 42_000L)
            fireRawEvent(audio::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_STOPPED)
            fireRawEvent(audio::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_END_REACHED)
            audio.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            expect(audio.getCurrentTimeSeconds()).toEqual(0.0)
            expect(emittedTimes.isEmpty()).toBe(true)
            expect(endedCount).toEqual(0)
            expect(playingStates.isEmpty()).toBe(true)

            audio.setSource(path, MediaSourceOptions(seekOffsetSeconds = 2.0))
            audio.flushCommandQueueForTest()
            audio.play()
            audio.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            if (LibVlcBindings.isAvailable) {
                expect(audio.armedGenerationForTest()).toEqual(audio.sessionGenerationForTest())
            }

            emittedTimes.clear()
            playingStates.clear()
            endedCount = 0

            val gate = CompletableDeferred<Unit>()
            val entered = audio.blockWorkerForTest(gate)
            runBlocking { withTimeoutOrNull(2_000L) { entered.await() } }

            audio.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            fireRawEvent(audio::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED, longArg = 42_000L)
            fireRawEvent(audio::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_STOPPED)
            fireRawEvent(audio::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_END_REACHED)

            gate.complete(Unit)
            audio.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()

            expect(endedCount).toEqual(0)
            expect(playingStates.none { !it }).toBe(true)
            expect(emittedTimes.none { it >= 2.0 }).toBe(true)
            expect(audio.getCurrentTimeSeconds() < 2.0).toBe(true)

            audio.stop()
            audio.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            expect(audio.armedGenerationForTest()).toEqual(0L)
            emittedTimes.clear()
            playingStates.clear()
            endedCount = 0

            fireRawEvent(audio::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED, longArg = 33_000L)
            fireRawEvent(audio::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_STOPPED)
            fireRawEvent(audio::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_END_REACHED)
            audio.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()

            expect(audio.getCurrentTimeSeconds()).toEqual(0.0)
            expect(emittedTimes.isEmpty()).toBe(true)
            expect(endedCount).toEqual(0)
            expect(playingStates.isEmpty()).toBe(true)
        } finally {
            audio.dispose()
        }
    }

    it("testOfficialVlcBufferingContractAndTimeChangedForwardProgressRecovery") {
        DesktopVlcMediaExtensionProvider.install("Desktop")
        val path = resolveTestMp4Path()
        val widget = DesktopNativeWidget("Desktop", "libvlc-video-buf")
        val impl = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "Desktop")
        try {
            val bufChanged = mutableListOf<Boolean>()
            val bufStateChanged = mutableListOf<Boolean>()
            impl.setOnBufferingChanged { bufChanged.add(it) }
            impl.setOnBufferingStateChanged { bufStateChanged.add(it) }
            impl.setMuted(true)
            // Use NONE preload so libvlc stays in NOTHING_SPECIAL while we exercise deterministic raw events.
            impl.setPreloadMode(MediaPreloadMode.NONE)
            impl.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            impl.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()

            if (LibVlcBindings.isAvailable) {
                // While paused (!playingIntent), OPENING and BUFFERING(<100) must NOT enter buffering.
                fireDesktopVlcRawEvent(impl::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_OPENING)
                fireDesktopVlcRawEvent(impl::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_BUFFERING, floatArg = 35f)
                impl.flushCommandQueueForTest()
                GenericUiThreading.flushAllQueues()
                expect(impl.isBuffering()).toBe(false)
                expect(bufChanged.isEmpty()).toBe(true)

                // Start playing (block worker around setSource/play? Instead hold playingIntent via setSource on NONE + manual play with test.mp4 or stall):
                // Call pause() after play() isn't desired; here test.mp4 is local so play() quickly hits PLAYING,
                // so we test OPENING/BUFFERING/TIME_CHANGED/pause/stop on a quiet non-playing-emitting source by using an HTTP URL with stalled payload:
            }
        } finally {
            impl.dispose()
        }

        // Exercise full playing-state buffering transitions deterministically on an unstarted/held loopback HTTP URL
        withLoopbackRangeHttpServer(
            payload = ByteArray(0),
            urlPath = "/stalled-buf.mp4",
            unseekableChunks = listOf(ByteArray(0)),
            chunkDelayMs = 60_000L
        ) { stalledUrl ->
            val widget2 = DesktopNativeWidget("Desktop", "libvlc-video-buf2")
            val video = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget2, platformName = "Desktop")
            try {
                val bufChanged = mutableListOf<Boolean>()
                val bufStateChanged = mutableListOf<Boolean>()
                video.setOnBufferingChanged { bufChanged.add(it) }
                video.setOnBufferingStateChanged { bufStateChanged.add(it) }
                video.setMuted(true)
                video.setSource(stalledUrl, MediaSourceOptions(seekOffsetSeconds = 0.0))
                video.play()
                video.flushCommandQueueForTest()
                GenericUiThreading.flushAllQueues()

                if (LibVlcBindings.isAvailable) {
                    // Normalize baseline to non-buffering before asserting synthetic transition sequence.
                    fireDesktopVlcRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_BUFFERING, floatArg = 100f)
                    video.flushCommandQueueForTest()
                    GenericUiThreading.flushAllQueues()
                    bufChanged.clear()
                    bufStateChanged.clear()

                    fireDesktopVlcRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_OPENING)
                    video.flushCommandQueueForTest()
                    GenericUiThreading.flushAllQueues()
                    expect(video.isBuffering()).toBe(true)
                    expect(bufChanged).toEqual(listOf(true))
                    expect(bufStateChanged).toEqual(listOf(true))

                    // >= 99.9f clears buffering
                    fireDesktopVlcRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_BUFFERING, floatArg = 99.95f)
                    video.flushCommandQueueForTest()
                    GenericUiThreading.flushAllQueues()
                    expect(video.isBuffering()).toBe(false)
                    expect(bufChanged).toEqual(listOf(true, false))

                    // BUFFERING(40f) -> PLAYING clears buffering
                    fireDesktopVlcRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_BUFFERING, floatArg = 40f)
                    video.flushCommandQueueForTest()
                    expect(video.isBuffering()).toBe(true)
                    fireDesktopVlcRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_PLAYING)
                    video.flushCommandQueueForTest()
                    GenericUiThreading.flushAllQueues()
                    expect(video.isBuffering()).toBe(false)

                    // BUFFERING(25f) -> TIME_CHANGED at 0ms stays buffering -> TIME_CHANGED at 300ms clears buffering
                    fireDesktopVlcRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_BUFFERING, floatArg = 25f)
                    fireDesktopVlcRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED, longArg = 0L)
                    video.flushCommandQueueForTest()
                    expect(video.isBuffering()).toBe(true)
                    fireDesktopVlcRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED, longArg = 300L)
                    video.flushCommandQueueForTest()
                    GenericUiThreading.flushAllQueues()
                    expect(video.isBuffering()).toBe(false)

                    // pause() clears buffering and emits false
                    fireDesktopVlcRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_BUFFERING, floatArg = 20f)
                    video.flushCommandQueueForTest()
                    expect(video.isBuffering()).toBe(true)
                    video.pause()
                    GenericUiThreading.flushAllQueues()
                    expect(video.isBuffering()).toBe(false)
                    expect(bufChanged.last()).toBe(false)

                    // stop() clears buffering and emits false
                    video.play()
                    video.flushCommandQueueForTest()
                    fireDesktopVlcRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_BUFFERING, floatArg = 20f)
                    video.flushCommandQueueForTest()
                    expect(video.isBuffering()).toBe(true)
                    video.stop()
                    GenericUiThreading.flushAllQueues()
                    expect(video.isBuffering()).toBe(false)
                    expect(bufChanged.last()).toBe(false)
                }
            } finally {
                video.dispose()
            }
        }
    }

    it("testNetworkPathMonitorRecoveryWhilePlayingAndPausedAndStartTimeReopen") {
        DesktopVlcMediaExtensionProvider.install("Desktop")
        val bytes = readAllFileBytes(resolveTestMp4Path())
        val requestRanges = mutableListOf<String?>()
        withLoopbackRangeHttpServer(
            payload = bytes,
            onRequest = { rng -> requestRanges.add(rng) }
        ) { url ->
            val widget = DesktopNativeWidget("Desktop", "libvlc-video-netmon")
            val video = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "Desktop")
            try {
                video.setMuted(true)
                video.setSource(url, MediaSourceOptions(seekOffsetSeconds = 1.5))
                video.play()

                var tries = 0
                while (tries < 140 && video.frameSwapCounter < 2L) {
                    usleep(25_000u)
                    video.tickVBlank()
                    tries++
                }
                if (LibVlcBindings.isAvailable) {
                    expect(video.lastCreatedMediaOptionsForTest.contains(":http-reconnect")).toBe(true)
                    val requestsBeforeRecovery = requestRanges.size

                    // Simulate network drop -> recovery while actively playing
                    DesktopVlcNetworkMonitor.notifyConnectivityForTest(false)
                    DesktopVlcNetworkMonitor.notifyConnectivityForTest(true)
                    video.flushCommandQueueForTest()
                    tries = 0
                    while (tries < 140 && requestRanges.size <= requestsBeforeRecovery) {
                        usleep(25_000u)
                        video.tickVBlank()
                        tries++
                    }
                    expect(video.isPlaying()).toBe(true)
                    expect(requestRanges.size > requestsBeforeRecovery).toBe(true)
                    expect(video.lastCreatedMediaOptionsForTest.any { it.startsWith(":start-time=") }).toBe(true)

                    // Simulate disconnect + reconnect while paused: must NOT auto-play, and play() must reopen cleanly
                    video.pause()
                    video.flushCommandQueueForTest()
                    val requestsBeforePausedDrop = requestRanges.size
                    MediaExtension.notifyNetworkConnectivityChanged(false)
                    MediaExtension.notifyNetworkConnectivityChanged(true)
                    video.flushCommandQueueForTest()
                    expect(video.isPlaying()).toBe(false)
                    expect(requestRanges.size).toEqual(requestsBeforePausedDrop)

                    video.play()
                    video.flushCommandQueueForTest()
                    tries = 0
                    while (tries < 140 && requestRanges.size <= requestsBeforePausedDrop) {
                        usleep(25_000u)
                        video.tickVBlank()
                        tries++
                    }
                    expect(video.isPlaying()).toBe(true)
                    expect(requestRanges.size > requestsBeforePausedDrop).toBe(true)

                    // Verify seekTo before play() while vlcState == 0 reopens fresh media at new :start-time
                    video.stop()
                    video.setPreloadMode(MediaPreloadMode.NONE)
                    video.setSource(url, MediaSourceOptions(seekOffsetSeconds = 0.0))
                    video.flushCommandQueueForTest()
                    video.seekTo(2.0)
                    video.play()
                    video.flushCommandQueueForTest()
                    expect(video.lastCreatedMediaOptionsForTest.contains(":start-time=2.0")).toBe(true)
                }
            } finally {
                video.dispose()
            }
        }
    }

    it("deduplicates spurious paused/stopped playing-state callbacks when idle in DesktopLibVlcVideoPlayerImpl and DesktopLibVlcAudioPlayerImpl") {
        DesktopVlcMediaExtensionProvider.install("Desktop")
        val path = resolveTestMp4Path()

        fun fireRawEvent(
            dispatch: (kotlinx.cinterop.COpaquePointer?) -> Unit,
            type: Int
        ) {
            memScoped {
                val buf = allocArray<ByteVar>(32)
                buf.reinterpret<IntVar>().pointed.value = type
                dispatch(buf)
            }
        }

        val widget = DesktopNativeWidget("Desktop", "libvlc-video-dedup")
        val video = DesktopLibVlcVideoPlayerImpl(nativeWidget = widget, platformName = "Desktop")
        try {
            val states = mutableListOf<Boolean>()
            video.setOnPlayingStateChanged { states.add(it) }
            video.setMuted(true)

            // Loading a source while idle must NOT emit spurious `false` states from :start-paused / STOPPED
            video.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            var tries = 0
            while (tries < 120 && !video.isMediaReady()) {
                usleep(25_000u)
                video.tickVBlank()
                tries++
            }
            video.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_PAUSED)
            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_STOPPED)
            video.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            expect(states.isEmpty()).toBe(true)

            // play() transitions false -> true exactly once even if EVENT_MEDIA_PLAYER_PLAYING arrives
            video.play()
            tries = 0
            while (tries < 120 && video.frameSwapCounter == 0L && LibVlcBindings.isAvailable) {
                usleep(25_000u)
                video.tickVBlank()
                tries++
            }
            video.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            expect(states).toEqual(listOf(true))

            // pause() transitions true -> false exactly once even if PAUSED/STOPPED events arrive afterward
            video.pause()
            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_PAUSED)
            fireRawEvent(video::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_STOPPED)
            video.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            expect(states).toEqual(listOf(true, false))
        } finally {
            video.dispose()
        }

        val audio = DesktopLibVlcAudioPlayerImpl()
        try {
            val states = mutableListOf<Boolean>()
            audio.setOnPlayingStateChanged { states.add(it) }
            audio.setVolume(0.0f)

            audio.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            audio.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            fireRawEvent(audio::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_PAUSED)
            fireRawEvent(audio::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_STOPPED)
            audio.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            expect(states.isEmpty()).toBe(true)

            audio.play()
            audio.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            expect(states).toEqual(listOf(true))

            audio.stop()
            fireRawEvent(audio::onRawVlcEvent, LibVlcBindings.EVENT_MEDIA_PLAYER_STOPPED)
            audio.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            expect(states).toEqual(listOf(true, false))
        } finally {
            audio.dispose()
        }
    }
}
