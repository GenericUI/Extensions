package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import uk.co.caprica.vlcj.player.base.State

private fun resolveJvmTestMp4Path(): String {
    val candidates = listOf(
        "test.mp4",
        "extensions/media/media/test.mp4",
        "../extensions/media/media/test.mp4",
        "../../extensions/media/media/test.mp4",
        "../../../extensions/media/media/test.mp4"
    )
    return candidates.firstOrNull { File(it).isFile } ?: "test.mp4"
}

private fun swingEbmlId(id: Long): ByteArray {
    var count = 1
    while (count < 4 && (id ushr (8 * count)) != 0L) count++
    return ByteArray(count) { idx -> ((id ushr (8 * (count - 1 - idx))) and 0xFFL).toByte() }
}

private fun swingEbmlVint(size: Int): ByteArray {
    for (width in 1..4) {
        val max = (1 shl (7 * width)) - 2
        if (size <= max) {
            val encoded = size.toLong() or (1L shl (7 * width))
            return ByteArray(width) { idx -> ((encoded ushr (8 * (width - 1 - idx))) and 0xFFL).toByte() }
        }
    }
    error("EBML size too large: $size")
}

private fun swingEbmlElem(id: Long, payload: ByteArray): ByteArray = swingEbmlId(id) + swingEbmlVint(payload.size) + payload

private fun swingEbmlUInt(id: Long, value: Long): ByteArray {
    val body = if (value == 0L) byteArrayOf(0) else {
        val list = mutableListOf<Byte>()
        var rem = value
        while (rem > 0L) {
            list.add(0, (rem and 0xFFL).toByte())
            rem = rem ushr 8
        }
        list.toByteArray()
    }
    return swingEbmlElem(id, body)
}

private fun swingEbmlUInt32Be(id: Long, value: Long): ByteArray = swingEbmlElem(
    id,
    byteArrayOf(
        ((value ushr 24) and 0xFFL).toByte(),
        ((value ushr 16) and 0xFFL).toByte(),
        ((value ushr 8) and 0xFFL).toByte(),
        (value and 0xFFL).toByte()
    )
)

private fun swingEbmlFloat32(id: Long, value: Float): ByteArray {
    val bits = value.toRawBits()
    return swingEbmlElem(
        id,
        byteArrayOf(
            ((bits ushr 24) and 0xFF).toByte(),
            ((bits ushr 16) and 0xFF).toByte(),
            ((bits ushr 8) and 0xFF).toByte(),
            (bits and 0xFF).toByte()
        )
    )
}

private data class SwingSyntheticMkvBundle(
    val fullFile: ByteArray,
    val headerPrefix: ByteArray,
    val clusters: List<ByteArray>
)

private fun buildSwingTwoTrackVideoOnlyCuesMkv(
    clusterCount: Int = 45,
    voidPadBytesPerCluster: Int = 400_000
): SwingSyntheticMkvBundle {
    val header = swingEbmlElem(
        0x1A45DFA3L,
        swingEbmlElem(0x4282L, "matroska".encodeToByteArray()) +
            swingEbmlUInt(0x4287L, 4L) +
            swingEbmlUInt(0x4285L, 2L)
    )
    val info = swingEbmlElem(0x1549A966L, swingEbmlUInt(0x2AD7B1L, 1_000_000L) + swingEbmlFloat32(0x4489L, (clusterCount * 2000).toFloat()))
    val bmpHdr = ByteArray(40)
    fun putInt32Le(buf: ByteArray, off: Int, v: Int) {
        buf[off] = (v and 0xFF).toByte()
        buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
        buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
        buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
    putInt32Le(bmpHdr, 0, 40); putInt32Le(bmpHdr, 4, 16); putInt32Le(bmpHdr, 8, 16)
    bmpHdr[12] = 1; bmpHdr[14] = 24; putInt32Le(bmpHdr, 20, 16 * 16 * 3)
    val vidFrame = ByteArray(16 * 16 * 3) { 0x60.toByte() }
    val audFrame = ByteArray(16_000) { 0x00 }
    val voidPad = if (voidPadBytesPerCluster > 0) swingEbmlElem(0xECL, ByteArray(voidPadBytesPerCluster)) else ByteArray(0)

    val t1 = swingEbmlElem(
        0xAEL,
        swingEbmlUInt(0xD7L, 1L) + swingEbmlUInt(0x73C5L, 1L) + swingEbmlUInt(0x83L, 1L) +
            swingEbmlElem(0x86L, "V_MS/VFW/FOURCC".encodeToByteArray()) +
            swingEbmlElem(0x63A2L, bmpHdr) +
            swingEbmlElem(0xE0L, swingEbmlUInt(0xB0L, 16L) + swingEbmlUInt(0xBAL, 16L))
    )
    val t2 = swingEbmlElem(
        0xAEL,
        swingEbmlUInt(0xD7L, 2L) + swingEbmlUInt(0x73C5L, 2L) + swingEbmlUInt(0x83L, 2L) +
            swingEbmlElem(0x86L, "A_PCM/INT/LIT".encodeToByteArray()) +
            swingEbmlElem(0xE1L, swingEbmlFloat32(0xB5L, 8000f) + swingEbmlUInt(0x9FL, 1L) + swingEbmlUInt(0x6264L, 16L))
    )
    val tracks = swingEbmlElem(0x1654AE6BL, t1 + t2)

    fun makeSeekHead(infoPos: Long, tracksPos: Long, cuesPos: Long): ByteArray {
        fun se(idBytes: ByteArray, pos: Long) =
            swingEbmlElem(0x4DBBL, swingEbmlElem(0x53ABL, idBytes) + swingEbmlUInt32Be(0x53ACL, pos))
        return swingEbmlElem(
            0x114D9B74L,
            se(swingEbmlId(0x1549A966L), infoPos) +
                se(swingEbmlId(0x1654AE6BL), tracksPos) +
                se(swingEbmlId(0x1C53BB6BL), cuesPos)
        )
    }

    val clusters = (0 until clusterCount).map { ci ->
        val tc = (ci * 2000).toLong()
        val sb1a = swingEbmlElem(0xA3L, byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte()) + vidFrame)
        val sb2a = swingEbmlElem(0xA3L, byteArrayOf(0x82.toByte(), 0x00, 0x00, 0x80.toByte()) + audFrame)
        val sb1b = swingEbmlElem(0xA3L, byteArrayOf(0x81.toByte(), 0x03, 0xE8.toByte(), 0x80.toByte()) + vidFrame)
        val sb2b = swingEbmlElem(0xA3L, byteArrayOf(0x82.toByte(), 0x03, 0xE8.toByte(), 0x80.toByte()) + audFrame)
        swingEbmlElem(0x1F43B675L, swingEbmlUInt(0xE7L, tc) + sb1a + sb2a + sb1b + sb2b + voidPad)
    }
    val sh0 = makeSeekHead(0L, 0L, 0L)
    val infoPos = sh0.size.toLong()
    val tracksPos = infoPos + info.size
    var cursor = tracksPos + tracks.size
    val cuePoints = mutableListOf<ByteArray>()
    for (ci in 0 until clusterCount) {
        cuePoints.add(
            swingEbmlElem(
                0xBBL,
                swingEbmlUInt(0xB3L, (ci * 2000).toLong()) +
                    swingEbmlElem(0xB7L, swingEbmlUInt(0xF7L, 1L) + swingEbmlUInt(0xF1L, cursor))
            )
        )
        cursor += clusters[ci].size
    }
    val shFinal = makeSeekHead(infoPos, tracksPos, cursor)
    val cuesBytes = swingEbmlElem(0x1C53BB6BL, cuePoints.fold(ByteArray(0)) { acc, b -> acc + b })
    val totalSegBodySize = shFinal.size + info.size + tracks.size + clusters.sumOf { it.size } + cuesBytes.size
    val segHeader = swingEbmlId(0x18538067L) + swingEbmlVint(totalSegBodySize)
    val full = ByteArray(header.size + segHeader.size + totalSegBodySize)
    var pos = 0
    fun append(b: ByteArray) { b.copyInto(full, pos); pos += b.size }
    append(header); append(segHeader); append(shFinal); append(info); append(tracks)
    clusters.forEach(::append)
    append(cuesBytes)
    val prefixSize = header.size + segHeader.size + shFinal.size + info.size + tracks.size
    return SwingSyntheticMkvBundle(full, full.copyOfRange(0, prefixSize), clusters)
}

private fun buildSwingLiveStreamingMkv(clusterCount: Int = 35): SwingSyntheticMkvBundle {
    val header = swingEbmlElem(
        0x1A45DFA3L,
        swingEbmlElem(0x4282L, "matroska".encodeToByteArray()) +
            swingEbmlUInt(0x4287L, 4L) +
            swingEbmlUInt(0x4285L, 2L)
    )
    // Streaming MKV: Info has TimecodeScale only (no Duration), unknown Segment size, no SeekHead/Cues.
    val info = swingEbmlElem(0x1549A966L, swingEbmlUInt(0x2AD7B1L, 1_000_000L))
    val bmpHdr = ByteArray(40)
    fun putInt32Le(buf: ByteArray, off: Int, v: Int) {
        buf[off] = (v and 0xFF).toByte()
        buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
        buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
        buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
    putInt32Le(bmpHdr, 0, 40); putInt32Le(bmpHdr, 4, 16); putInt32Le(bmpHdr, 8, 16)
    bmpHdr[12] = 1; bmpHdr[14] = 24; putInt32Le(bmpHdr, 20, 16 * 16 * 3)
    val vidFrame = ByteArray(16 * 16 * 3) { 0x60.toByte() }
    val audFrame = ByteArray(16_000) { 0x00 }
    val t1 = swingEbmlElem(
        0xAEL,
        swingEbmlUInt(0xD7L, 1L) + swingEbmlUInt(0x73C5L, 1L) + swingEbmlUInt(0x83L, 1L) +
            swingEbmlElem(0x86L, "V_MS/VFW/FOURCC".encodeToByteArray()) +
            swingEbmlElem(0x63A2L, bmpHdr) +
            swingEbmlElem(0xE0L, swingEbmlUInt(0xB0L, 16L) + swingEbmlUInt(0xBAL, 16L))
    )
    val t2 = swingEbmlElem(
        0xAEL,
        swingEbmlUInt(0xD7L, 2L) + swingEbmlUInt(0x73C5L, 2L) + swingEbmlUInt(0x83L, 2L) +
            swingEbmlElem(0x86L, "A_PCM/INT/LIT".encodeToByteArray()) +
            swingEbmlElem(0xE1L, swingEbmlFloat32(0xB5L, 8000f) + swingEbmlUInt(0x9FL, 1L) + swingEbmlUInt(0x6264L, 16L))
    )
    val tracks = swingEbmlElem(0x1654AE6BL, t1 + t2)
    val segHeader = swingEbmlId(0x18538067L) + byteArrayOf(
        0x01, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()
    )
    val prefix = header + segHeader + info + tracks
    val clusters = (0 until clusterCount).map { ci ->
        val tc = (ci * 1000).toLong()
        val sb1 = swingEbmlElem(0xA3L, byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte()) + vidFrame)
        val sb2 = swingEbmlElem(0xA3L, byteArrayOf(0x82.toByte(), 0x00, 0x00, 0x80.toByte()) + audFrame)
        swingEbmlElem(0x1F43B675L, swingEbmlUInt(0xE7L, tc) + sb1 + sb2)
    }
    return SwingSyntheticMkvBundle(ByteArray(0), prefix, clusters)
}

private fun buildSwingDualAudioMkv(clusterCount: Int = 20): SwingSyntheticMkvBundle {
    val header = swingEbmlElem(
        0x1A45DFA3L,
        swingEbmlElem(0x4282L, "matroska".encodeToByteArray()) +
            swingEbmlUInt(0x4287L, 4L) +
            swingEbmlUInt(0x4285L, 2L)
    )
    val info = swingEbmlElem(0x1549A966L, swingEbmlUInt(0x2AD7B1L, 1_000_000L) + swingEbmlFloat32(0x4489L, (clusterCount * 1000).toFloat()))
    val bmpHdr = ByteArray(40)
    fun putInt32Le(buf: ByteArray, off: Int, v: Int) {
        buf[off] = (v and 0xFF).toByte()
        buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
        buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
        buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
    putInt32Le(bmpHdr, 0, 40); putInt32Le(bmpHdr, 4, 16); putInt32Le(bmpHdr, 8, 16)
    bmpHdr[12] = 1; bmpHdr[14] = 24; putInt32Le(bmpHdr, 20, 16 * 16 * 3)
    val vidFrame = ByteArray(16 * 16 * 3) { 0x60.toByte() }
    val audFrame = ByteArray(16_000) { 0x00 }
    val t1 = swingEbmlElem(
        0xAEL,
        swingEbmlUInt(0xD7L, 1L) + swingEbmlUInt(0x73C5L, 1L) + swingEbmlUInt(0x83L, 1L) +
            swingEbmlElem(0x86L, "V_MS/VFW/FOURCC".encodeToByteArray()) +
            swingEbmlElem(0x63A2L, bmpHdr) +
            swingEbmlElem(0xE0L, swingEbmlUInt(0xB0L, 16L) + swingEbmlUInt(0xBAL, 16L))
    )
    fun audioTrack(num: Long, name: String, lang: String) = swingEbmlElem(
        0xAEL,
        swingEbmlUInt(0xD7L, num) + swingEbmlUInt(0x73C5L, num) + swingEbmlUInt(0x83L, 2L) +
            swingEbmlElem(0x536EL, name.encodeToByteArray()) +
            swingEbmlElem(0x22B59CL, lang.encodeToByteArray()) +
            swingEbmlElem(0x86L, "A_PCM/INT/LIT".encodeToByteArray()) +
            swingEbmlElem(0xE1L, swingEbmlFloat32(0xB5L, 8000f) + swingEbmlUInt(0x9FL, 1L) + swingEbmlUInt(0x6264L, 16L))
    )
    val tracks = swingEbmlElem(0x1654AE6BL, t1 + audioTrack(2L, "English", "eng") + audioTrack(3L, "Japanese", "jpn"))
    fun makeSeekHead(infoPos: Long, tracksPos: Long, cuesPos: Long): ByteArray {
        fun se(idBytes: ByteArray, pos: Long) =
            swingEbmlElem(0x4DBBL, swingEbmlElem(0x53ABL, idBytes) + swingEbmlUInt32Be(0x53ACL, pos))
        return swingEbmlElem(
            0x114D9B74L,
            se(swingEbmlId(0x1549A966L), infoPos) +
                se(swingEbmlId(0x1654AE6BL), tracksPos) +
                se(swingEbmlId(0x1C53BB6BL), cuesPos)
        )
    }
    val clusters = (0 until clusterCount).map { ci ->
        val tc = (ci * 1000).toLong()
        val sb1 = swingEbmlElem(0xA3L, byteArrayOf(0x81.toByte(), 0x00, 0x00, 0x80.toByte()) + vidFrame)
        val sb2 = swingEbmlElem(0xA3L, byteArrayOf(0x82.toByte(), 0x00, 0x00, 0x80.toByte()) + audFrame)
        val sb3 = swingEbmlElem(0xA3L, byteArrayOf(0x83.toByte(), 0x00, 0x00, 0x80.toByte()) + audFrame)
        swingEbmlElem(0x1F43B675L, swingEbmlUInt(0xE7L, tc) + sb1 + sb2 + sb3)
    }
    val sh0 = makeSeekHead(0L, 0L, 0L)
    val infoPos = sh0.size.toLong()
    val tracksPos = infoPos + info.size
    var cursor = tracksPos + tracks.size
    val cuePoints = mutableListOf<ByteArray>()
    for (ci in 0 until clusterCount) {
        cuePoints.add(
            swingEbmlElem(
                0xBBL,
                swingEbmlUInt(0xB3L, (ci * 1000).toLong()) +
                    swingEbmlElem(0xB7L, swingEbmlUInt(0xF7L, 1L) + swingEbmlUInt(0xF1L, cursor))
            )
        )
        cursor += clusters[ci].size
    }
    val shFinal = makeSeekHead(infoPos, tracksPos, cursor)
    val cuesBytes = swingEbmlElem(0x1C53BB6BL, cuePoints.fold(ByteArray(0)) { acc, b -> acc + b })
    val totalSegBodySize = shFinal.size + info.size + tracks.size + clusters.sumOf { it.size } + cuesBytes.size
    val segHeader = swingEbmlId(0x18538067L) + swingEbmlVint(totalSegBodySize)
    val full = ByteArray(header.size + segHeader.size + totalSegBodySize)
    var pos = 0
    fun append(b: ByteArray) { b.copyInto(full, pos); pos += b.size }
    append(header); append(segHeader); append(shFinal); append(info); append(tracks)
    clusters.forEach(::append)
    append(cuesBytes)
    val prefixSize = header.size + segHeader.size + shFinal.size + info.size + tracks.size
    return SwingSyntheticMkvBundle(full, full.copyOfRange(0, prefixSize), clusters)
}

private inline fun withSwingRangeHttpServer(
    payload: ByteArray,
    urlPath: String = "/video.mp4",
    contentType: String = "video/mp4",
    chunkDelayMs: Long = 0L,
    noinline onRequest: (() -> Unit)? = null,
    block: (String) -> Unit
) {
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val httpExecutor = Executors.newCachedThreadPool()
    server.executor = httpExecutor
    server.createContext(urlPath) { exchange ->
        onRequest?.invoke()
        if (chunkDelayMs > 0L) {
            try { Thread.sleep(chunkDelayMs) } catch (_: InterruptedException) {}
        }
        val headers = exchange.responseHeaders
        headers.add("Accept-Ranges", "bytes")
        headers.add("Content-Type", contentType)
        val rangeHeader = exchange.requestHeaders.getFirst("Range")
        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            val spec = rangeHeader.removePrefix("bytes=").substringBefore(',').trim()
            val startStr = spec.substringBefore('-')
            val endStr = spec.substringAfter('-', "")
            val start = startStr.toIntOrNull()?.coerceIn(0, (payload.size - 1).coerceAtLeast(0)) ?: 0
            val end = endStr.toIntOrNull()?.coerceIn(start, (payload.size - 1).coerceAtLeast(start))
                ?: (payload.size - 1).coerceAtLeast(start)
            val len = (end - start + 1).coerceAtLeast(0)
            headers.add("Content-Range", "bytes $start-$end/${payload.size}")
            exchange.sendResponseHeaders(206, len.toLong())
            if (!exchange.requestMethod.equals("HEAD", ignoreCase = true)) {
                try { exchange.responseBody.use { os -> os.write(payload, start, len) } } catch (_: Throwable) {}
            } else {
                try { exchange.responseBody.close() } catch (_: Throwable) {}
            }
        } else {
            exchange.sendResponseHeaders(200, payload.size.toLong())
            if (!exchange.requestMethod.equals("HEAD", ignoreCase = true)) {
                try { exchange.responseBody.use { os -> os.write(payload) } } catch (_: Throwable) {}
            } else {
                try { exchange.responseBody.close() } catch (_: Throwable) {}
            }
        }
    }
    server.start()
    try {
        block("http://127.0.0.1:${server.address.port}$urlPath")
    } finally {
        server.stop(0)
        httpExecutor.shutdownNow()
    }
}

/**
 * Verifies [SwingVideoPlayerImpl] and [SwingAudioPlayerImpl] event-driven VLC frontend parity
 * (`:start-paused` preload, serial executor non-blocking calls, `IntBuffer` double-buffered frames,
 * [VideoResizeMode] switching, and clean `dispose()`).
 */
@JestSuite
val swingLibVlcFrontendParitySuite: JestSuiteNode = jestSuite("SwingLibVlcFrontendParityTest") {

    it("testSwingVideoAndAudioPlayersStartPausedLifecycleAndResizeWithoutDeadlock") {
        SwingMediaExtensionProvider.install()
        val path = resolveJvmTestMp4Path()
        val video = SwingVideoPlayerImpl()
        val audio = SwingAudioPlayerImpl()
        try {
            var ready = false
            video.setOnMediaReady { ready = true }
            video.setPreloadMode(MediaPreloadMode.AUTO)
            video.setMuted(true)
            video.enableOffscreenFrameCapture(true)
            video.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))

            var tries = 0
            while (tries < 120 && !video.isMediaReady()) {
                Thread.sleep(25L)
                tries++
            }
            expect(video.isMediaReady()).toBe(true)
            expect(ready).toBe(true)
            expect(video.isPlaying()).toBe(false)

            video.play()
            expect(video.isPlaying()).toBe(true)
            tries = 0
            while (tries < 120 && video.getPresentedFrameCount() < 2L) {
                Thread.sleep(25L)
                tries++
            }
            if (video.getPresentedFrameCount() > 0L) {
                val frame = video.copyLatestVideoFrame()
                expect(frame).toBeNotNull()
                expect(frame!!.pixelFormat).toEqual(PixelFormat.RGBA_8888)
                expect(frame.width > 0 && frame.height > 0).toBe(true)
            }

            for (mode in listOf(VideoResizeMode.FILL, VideoResizeMode.STRETCH, VideoResizeMode.FIT)) {
                video.setResizeMode(mode)
            }

            video.pause()
            expect(video.isPlaying()).toBe(false)
            video.stop()
            expect(video.isPlaying()).toBe(false)

            audio.setVolume(0.0f)
            audio.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            expect(audio.isMediaReady()).toBe(true)
            audio.play()
            expect(audio.isPlaying()).toBe(true)
            Thread.sleep(50L)
            audio.stop()
            expect(audio.isPlaying()).toBe(false)
        } finally {
            video.dispose()
            audio.dispose()
        }
    }

    it("testSwingRemoteHttpRangeResumeHoldsSeekBarrierAndPausedPreloadSeek") {
        SwingMediaExtensionProvider.install()
        val payload = File(resolveJvmTestMp4Path()).readBytes()
        withSwingRangeHttpServer(payload) { url ->
            val video = SwingVideoPlayerImpl()
            try {
            val emittedTimes = Collections.synchronizedList(mutableListOf<Double>())
            video.setOnTimeUpdate { emittedTimes.add(it) }
            video.setMuted(true)
            video.enableOffscreenFrameCapture(true)

            // 1. Direct remote resume at 2.5s must hold target across load/seek and never emit < 1.5s.
            video.setSource(url, MediaSourceOptions(seekOffsetSeconds = 2.5))
            expect(video.getCurrentTimeSeconds() >= 2.4).toBe(true)
            video.play()

            var tries = 0
            while (tries < 140 && video.getPresentedFrameCount() < 2L) {
                expect(video.getCurrentTimeSeconds() >= 1.5).toBe(true)
                Thread.sleep(25L)
                tries++
            }
            val snapshot1 = synchronized(emittedTimes) { emittedTimes.toList() }
            expect(snapshot1.none { it < 1.5 }).toBe(true)
            if (video.isMediaReady()) {
                expect(video.getCurrentTimeSeconds() >= 2.0).toBe(true)
            }

            // 2. Paused (:start-paused) remote load at 2.0s followed by play() preserves position.
            video.stop()
            synchronized(emittedTimes) { emittedTimes.clear() }
            video.setPreloadMode(MediaPreloadMode.AUTO)
            video.setSource(url, MediaSourceOptions(seekOffsetSeconds = 2.0))
            expect(video.getCurrentTimeSeconds() >= 1.9).toBe(true)
            tries = 0
            while (tries < 100 && !video.isMediaReady()) {
                expect(video.getCurrentTimeSeconds() >= 1.9).toBe(true)
                Thread.sleep(25L)
                tries++
            }
            video.play()
            tries = 0
            while (tries < 100 && synchronized(emittedTimes) { emittedTimes.isEmpty() }) {
                Thread.sleep(25L)
                tries++
            }
            val snapshot2 = synchronized(emittedTimes) { emittedTimes.toList() }
            expect(snapshot2.none { it < 1.2 }).toBe(true)
            } finally {
                video.dispose()
            }
        }
    }

    it("testSwingExtensionlessHttpMkvVideoOnlyCuesSeeksInBoundedRangeRequests") {
        SwingMediaExtensionProvider.install()
        val bundle = buildSwingTwoTrackVideoOnlyCuesMkv(clusterCount = 45, voidPadBytesPerCluster = 400_000)
        val payload = bundle.fullFile
        val requests = Collections.synchronizedList(mutableListOf<String?>())
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/stream/show/1/5") { exchange ->
            val headers = exchange.responseHeaders
            headers.add("Accept-Ranges", "bytes")
            headers.add("Content-Type", "video/x-matroska")
            val rangeHeader = exchange.requestHeaders.getFirst("Range")
            requests.add(rangeHeader)
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                val spec = rangeHeader.removePrefix("bytes=").substringBefore(',').trim()
                val startStr = spec.substringBefore('-')
                val endStr = spec.substringAfter('-', "")
                val start = startStr.toIntOrNull()?.coerceIn(0, (payload.size - 1).coerceAtLeast(0)) ?: 0
                val end = endStr.toIntOrNull()?.coerceIn(start, (payload.size - 1).coerceAtLeast(start))
                    ?: (payload.size - 1).coerceAtLeast(start)
                val len = (end - start + 1).coerceAtLeast(0)
                headers.add("Content-Range", "bytes $start-$end/${payload.size}")
                exchange.sendResponseHeaders(206, len.toLong())
                if (!exchange.requestMethod.equals("HEAD", ignoreCase = true)) {
                    try {
                        exchange.responseBody.use { os -> os.write(payload, start, len) }
                    } catch (_: Throwable) {
                    }
                } else {
                    try { exchange.responseBody.close() } catch (_: Throwable) {}
                }
            } else {
                exchange.sendResponseHeaders(200, payload.size.toLong())
                if (!exchange.requestMethod.equals("HEAD", ignoreCase = true)) {
                    try {
                        exchange.responseBody.use { os -> os.write(payload) }
                    } catch (_: Throwable) {
                    }
                } else {
                    try { exchange.responseBody.close() } catch (_: Throwable) {}
                }
            }
        }
        server.start()
        val url = "http://127.0.0.1:${server.address.port}/v1/stream/show/1/5"
        val video = SwingVideoPlayerImpl()
        try {
            var ended = false
            val emittedTimes = Collections.synchronizedList(mutableListOf<Double>())
            video.setOnEnded { ended = true }
            video.setOnTimeUpdate { emittedTimes.add(it) }
            video.setMuted(true)
            video.setSource(url, MediaSourceOptions(seekOffsetSeconds = 60.0))
            video.play()

            var tries = 0
            while (tries < 140 && synchronized(emittedTimes) { emittedTimes.none { it >= 52.0 } }) {
                Thread.sleep(25L)
                tries++
            }
            if (video.isMediaReady()) {
                expect(ended).toBe(false)
                expect(video.getCurrentTimeSeconds() >= 52.0).toBe(true)
                expect(requests.size <= 38).toBe(true)

                val beforeMidSeek = requests.size
                video.seekTo(20.0)
                tries = 0
                while (tries < 100 && synchronized(emittedTimes) { emittedTimes.none { it in 15.0..30.0 } }) {
                    Thread.sleep(25L)
                    tries++
                }
                expect(ended).toBe(false)
                expect((requests.size - beforeMidSeek) <= 20).toBe(true)
            }
        } finally {
            video.dispose()
            server.stop(0)
        }
    }

    it("testSwingUnseekableHttpStreamNeverMutesAndEmitsTimeUpdates") {
        SwingMediaExtensionProvider.install()
        val liveMkv = buildSwingLiveStreamingMkv(clusterCount = 35)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val httpExecutor = Executors.newCachedThreadPool()
        server.executor = httpExecutor
        server.createContext("/live.mkv") { exchange ->
            exchange.responseHeaders.add("Content-Type", "video/x-matroska")
            if (exchange.requestMethod.equals("HEAD", ignoreCase = true)) {
                exchange.sendResponseHeaders(200, -1L)
                try { exchange.responseBody.close() } catch (_: Throwable) {}
                return@createContext
            }
            exchange.sendResponseHeaders(200, 0L)
            try {
                exchange.responseBody.use { os ->
                    os.write(liveMkv.headerPrefix + liveMkv.clusters[0] + liveMkv.clusters[1])
                    os.flush()
                    for (cluster in liveMkv.clusters.drop(2)) {
                        Thread.sleep(100L)
                        os.write(cluster)
                        os.flush()
                    }
                }
            } catch (_: Throwable) {
            }
        }
        server.start()
        val url = "http://127.0.0.1:${server.address.port}/live.mkv"
        val video = SwingVideoPlayerImpl()
        try {
            val emittedTimes = Collections.synchronizedList(mutableListOf<Double>())
            video.setOnTimeUpdate { emittedTimes.add(it) }
            video.setMuted(false)
            // buildSwingLiveStreamingMkv(35) spans 0s..34s, so use an in-range :start-time offset.
            video.setSource(url, MediaSourceOptions(seekOffsetSeconds = 2.0))
            video.play()

            var tries = 0
            while (tries < 200 && synchronized(emittedTimes) { emittedTimes.isEmpty() }) {
                Thread.sleep(25L)
                tries++
            }
            if (video.isMediaReady()) {
                expect(video.appliedInstanceArgsForTest.contains("--deinterlace=-1")).toBe(true)
                expect(video.appliedInstanceArgsForTest.contains("--deinterlace=1")).toBe(false)
                expect(video.isPlaying()).toBe(true)
                expect(video.isMuted()).toBe(false)
                expect(video.audioMutedForTest() != true).toBe(true)
                expect(synchronized(emittedTimes) { emittedTimes.isNotEmpty() }).toBe(true)
            }
        } finally {
            video.dispose()
            server.stop(0)
            httpExecutor.shutdownNow()
        }
    }

    it("testSwingRemoteResumeUsesStartTimeAndNeverMutes") {
        SwingMediaExtensionProvider.install()
        val payload = File(resolveJvmTestMp4Path()).readBytes()
        withSwingRangeHttpServer(payload) { url ->
            val video = SwingVideoPlayerImpl()
            try {
                val emittedTimes = Collections.synchronizedList(mutableListOf<Double>())
                video.setOnTimeUpdate { emittedTimes.add(it) }
                video.setMuted(false)
                video.setSource(url, MediaSourceOptions(seekOffsetSeconds = 2.0))
                video.play()

                var tries = 0
                while (tries < 200 && synchronized(emittedTimes) { emittedTimes.none { it >= 1.5 } }) {
                    Thread.sleep(25L)
                    tries++
                }
                if (video.isMediaReady()) {
                    expect(video.appliedInstanceArgsForTest.contains("--deinterlace=-1")).toBe(true)
                    expect(video.appliedInstanceArgsForTest.contains("--deinterlace=1")).toBe(false)
                    expect(video.isPlaying()).toBe(true)
                    expect(video.isMuted()).toBe(false)
                    expect(video.audioMutedForTest() != true).toBe(true)
                    expect(synchronized(emittedTimes) { emittedTimes.any { it >= 1.5 } }).toBe(true)
                }
            } finally {
                video.dispose()
            }
        }
    }

    it("testSwingGenerationFenceDropsStaleEventsWhenDisarmedOrMismatchedDuringSetSourceSwitch") {
        SwingMediaExtensionProvider.install()
        val path = resolveJvmTestMp4Path()

        // 1. SwingVideoPlayerImpl
        val video = SwingVideoPlayerImpl()
        try {
            val emittedTimes = Collections.synchronizedList(mutableListOf<Double>())
            val playingStates = Collections.synchronizedList(mutableListOf<Boolean>())
            var endedCount = 0
            video.setOnTimeUpdate { emittedTimes.add(it) }
            video.setOnPlayingStateChanged { playingStates.add(it) }
            video.setOnEnded { endedCount++ }
            video.setMuted(true)
            expect(video.armedGenerationForTest()).toEqual(0L)

            video.setSource(path, MediaSourceOptions(seekOffsetSeconds = 2.0))
            video.flushCommandQueueForTest()
            video.play()
            video.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()

            val videoMp = video.mediaPlayerForTest()
            val videoAdapter = video.eventAdapterForTest()
            if (videoMp != null) {
                expect(video.armedGenerationForTest()).toEqual(video.sessionGenerationForTest())
            }

            synchronized(emittedTimes) { emittedTimes.clear() }
            synchronized(playingStates) { playingStates.clear() }
            endedCount = 0

            val gate = CountDownLatch(1)
            val entered = video.blockWorkerForTest(gate)
            entered.await(2L, TimeUnit.SECONDS)

            video.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            if (videoMp != null) {
                videoAdapter.timeChanged(videoMp, 42_000L)
                videoAdapter.positionChanged(videoMp, 0.85f)
                videoAdapter.stopped(videoMp)
                videoAdapter.finished(videoMp)
            }

            gate.countDown()
            video.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()

            expect(endedCount).toEqual(0)
            expect(synchronized(playingStates) { playingStates.none { !it } }).toBe(true)
            expect(synchronized(emittedTimes) { emittedTimes.none { it >= 2.0 } }).toBe(true)
            expect(video.getCurrentTimeSeconds() < 2.0).toBe(true)

            video.stop()
            video.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            expect(video.armedGenerationForTest()).toEqual(0L)

            synchronized(emittedTimes) { emittedTimes.clear() }
            synchronized(playingStates) { playingStates.clear() }
            endedCount = 0

            if (videoMp != null) {
                videoAdapter.timeChanged(videoMp, 33_000L)
                videoAdapter.positionChanged(videoMp, 0.75f)
                videoAdapter.stopped(videoMp)
                videoAdapter.finished(videoMp)
            }
            video.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()

            expect(video.getCurrentTimeSeconds()).toEqual(0.0)
            expect(synchronized(emittedTimes) { emittedTimes.isEmpty() }).toBe(true)
            expect(endedCount).toEqual(0)
            expect(synchronized(playingStates) { playingStates.isEmpty() }).toBe(true)
        } finally {
            video.dispose()
        }

        // 2. SwingAudioPlayerImpl
        val audio = SwingAudioPlayerImpl()
        try {
            val emittedTimes = Collections.synchronizedList(mutableListOf<Double>())
            val playingStates = Collections.synchronizedList(mutableListOf<Boolean>())
            var endedCount = 0
            audio.setOnTimeUpdate { emittedTimes.add(it) }
            audio.setOnPlayingStateChanged { playingStates.add(it) }
            audio.setOnEnded { endedCount++ }
            audio.setVolume(0.0f)
            expect(audio.armedGenerationForTest()).toEqual(0L)

            audio.setSource(path, MediaSourceOptions(seekOffsetSeconds = 2.0))
            audio.flushCommandQueueForTest()
            audio.play()
            audio.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()

            val audioMp = audio.mediaPlayerForTest()
            val audioAdapter = audio.eventAdapterForTest()
            if (audioMp != null) {
                expect(audio.armedGenerationForTest()).toEqual(audio.sessionGenerationForTest())
            }

            synchronized(emittedTimes) { emittedTimes.clear() }
            synchronized(playingStates) { playingStates.clear() }
            endedCount = 0

            val gate = CountDownLatch(1)
            val entered = audio.blockWorkerForTest(gate)
            entered.await(2L, TimeUnit.SECONDS)

            audio.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            if (audioMp != null) {
                audioAdapter.timeChanged(audioMp, 42_000L)
                audioAdapter.stopped(audioMp)
                audioAdapter.finished(audioMp)
            }

            gate.countDown()
            audio.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()

            expect(endedCount).toEqual(0)
            expect(synchronized(playingStates) { playingStates.none { !it } }).toBe(true)
            expect(synchronized(emittedTimes) { emittedTimes.none { it >= 2.0 } }).toBe(true)
            expect(audio.getCurrentTimeSeconds() < 2.0).toBe(true)

            audio.stop()
            audio.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()
            expect(audio.armedGenerationForTest()).toEqual(0L)

            synchronized(emittedTimes) { emittedTimes.clear() }
            synchronized(playingStates) { playingStates.clear() }
            endedCount = 0

            if (audioMp != null) {
                audioAdapter.timeChanged(audioMp, 33_000L)
                audioAdapter.stopped(audioMp)
                audioAdapter.finished(audioMp)
            }
            audio.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()

            expect(audio.getCurrentTimeSeconds()).toEqual(0.0)
            expect(synchronized(emittedTimes) { emittedTimes.isEmpty() }).toBe(true)
            expect(endedCount).toEqual(0)
            expect(synchronized(playingStates) { playingStates.isEmpty() }).toBe(true)
        } finally {
            audio.dispose()
        }
    }

    it("testSwingOfficialVlcBufferingContractAndTimeChangedForwardProgressRecovery") {
        SwingMediaExtensionProvider.install()
        val path = resolveJvmTestMp4Path()

        // 1. Paused preload (!playingIntent) must NOT enter buffering on opening / buffering(<100).
        val pausedVideo = SwingVideoPlayerImpl()
        try {
            val bufChanged = Collections.synchronizedList(mutableListOf<Boolean>())
            pausedVideo.setOnBufferingChanged { bufChanged.add(it) }
            pausedVideo.setMuted(true)
            pausedVideo.setPreloadMode(MediaPreloadMode.NONE)
            pausedVideo.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            pausedVideo.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()

            val mp = pausedVideo.mediaPlayerForTest()
            val adapter = pausedVideo.eventAdapterForTest()
            if (mp != null) {
                adapter.opening(mp)
                adapter.buffering(mp, 35f)
                pausedVideo.flushCommandQueueForTest()
                GenericUiThreading.flushAllQueues()
                expect(pausedVideo.isBuffering()).toBe(false)
                expect(synchronized(bufChanged) { bufChanged.isEmpty() }).toBe(true)
            }
        } finally {
            pausedVideo.dispose()
        }

        // 2. Playing state buffering transitions on a held loopback HTTP stream
        val holdLatch = CountDownLatch(1)
        val requestReceived = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val httpExecutor = Executors.newCachedThreadPool()
        server.executor = httpExecutor
        server.createContext("/stalled-buf.mp4") { exchange ->
            exchange.responseHeaders.add("Content-Type", "video/mp4")
            exchange.sendResponseHeaders(200, 0L)
            requestReceived.countDown()
            try {
                holdLatch.await(10L, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
            }
            try { exchange.responseBody.close() } catch (_: Throwable) {}
        }
        server.start()
        val stalledUrl = "http://127.0.0.1:${server.address.port}/stalled-buf.mp4"
        val video = SwingVideoPlayerImpl()
        try {
            val bufChanged = Collections.synchronizedList(mutableListOf<Boolean>())
            val bufStateChanged = Collections.synchronizedList(mutableListOf<Boolean>())
            video.setOnBufferingChanged { bufChanged.add(it) }
            video.setOnBufferingStateChanged { bufStateChanged.add(it) }
            video.setMuted(true)
            video.setSource(stalledUrl, MediaSourceOptions(seekOffsetSeconds = 0.0))
            video.play()
            requestReceived.await(2L, TimeUnit.SECONDS)
            var settleTries = 0
            while (settleTries < 40 && !video.isBuffering()) {
                Thread.sleep(10L)
                video.flushCommandQueueForTest()
                settleTries++
            }
            video.flushCommandQueueForTest()
            GenericUiThreading.flushAllQueues()

            val mp = video.mediaPlayerForTest()
            val adapter = video.eventAdapterForTest()
            if (mp != null) {
                adapter.buffering(mp, 100f)
                video.flushCommandQueueForTest()
                GenericUiThreading.flushAllQueues()
                synchronized(bufChanged) { bufChanged.clear() }
                synchronized(bufStateChanged) { bufStateChanged.clear() }

                adapter.opening(mp)
                video.flushCommandQueueForTest()
                GenericUiThreading.flushAllQueues()
                expect(video.isBuffering()).toBe(true)
                expect(synchronized(bufChanged) { bufChanged.toList() }).toEqual(listOf(true))
                expect(synchronized(bufStateChanged) { bufStateChanged.toList() }).toEqual(listOf(true))

                adapter.buffering(mp, 99.95f)
                video.flushCommandQueueForTest()
                GenericUiThreading.flushAllQueues()
                expect(video.isBuffering()).toBe(false)
                expect(synchronized(bufChanged) { bufChanged.toList() }).toEqual(listOf(true, false))

                adapter.buffering(mp, 40f)
                video.flushCommandQueueForTest()
                expect(video.isBuffering()).toBe(true)
                adapter.playing(mp)
                video.flushCommandQueueForTest()
                GenericUiThreading.flushAllQueues()
                expect(video.isBuffering()).toBe(false)

                adapter.buffering(mp, 25f)
                adapter.timeChanged(mp, 0L)
                video.flushCommandQueueForTest()
                expect(video.isBuffering()).toBe(true)
                adapter.timeChanged(mp, 300L)
                video.flushCommandQueueForTest()
                GenericUiThreading.flushAllQueues()
                expect(video.isBuffering()).toBe(false)

                adapter.buffering(mp, 20f)
                video.flushCommandQueueForTest()
                expect(video.isBuffering()).toBe(true)
                video.pause()
                GenericUiThreading.flushAllQueues()
                expect(video.isBuffering()).toBe(false)
                expect(synchronized(bufChanged) { bufChanged.last() }).toBe(false)

                video.play()
                video.flushCommandQueueForTest()
                adapter.buffering(mp, 20f)
                video.flushCommandQueueForTest()
                expect(video.isBuffering()).toBe(true)
                video.stop()
                GenericUiThreading.flushAllQueues()
                expect(video.isBuffering()).toBe(false)
                expect(synchronized(bufChanged) { bufChanged.last() }).toBe(false)
            }
        } finally {
            holdLatch.countDown()
            video.dispose()
            server.stop(0)
            httpExecutor.shutdownNow()
        }
    }

    it("testSwingNetworkPathMonitorRecoveryWhilePlayingAndPausedAndStartTimeReopen") {
        SwingMediaExtensionProvider.install()
        val payload = File(resolveJvmTestMp4Path()).readBytes()
        val requestCount = java.util.concurrent.atomic.AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val httpExecutor = Executors.newCachedThreadPool()
        server.executor = httpExecutor
        server.createContext("/video.mp4") { exchange ->
            requestCount.incrementAndGet()
            val headers = exchange.responseHeaders
            headers.add("Accept-Ranges", "bytes")
            headers.add("Content-Type", "video/mp4")
            val rangeHeader = exchange.requestHeaders.getFirst("Range")
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                val spec = rangeHeader.removePrefix("bytes=").substringBefore(',').trim()
                val startStr = spec.substringBefore('-')
                val endStr = spec.substringAfter('-', "")
                val start = startStr.toIntOrNull()?.coerceIn(0, (payload.size - 1).coerceAtLeast(0)) ?: 0
                val end = endStr.toIntOrNull()?.coerceIn(start, (payload.size - 1).coerceAtLeast(start))
                    ?: (payload.size - 1).coerceAtLeast(start)
                val len = (end - start + 1).coerceAtLeast(0)
                headers.add("Content-Range", "bytes $start-$end/${payload.size}")
                exchange.sendResponseHeaders(206, len.toLong())
                if (!exchange.requestMethod.equals("HEAD", ignoreCase = true)) {
                    try { exchange.responseBody.use { os -> os.write(payload, start, len) } } catch (_: Throwable) {}
                } else {
                    try { exchange.responseBody.close() } catch (_: Throwable) {}
                }
            } else {
                exchange.sendResponseHeaders(200, payload.size.toLong())
                if (!exchange.requestMethod.equals("HEAD", ignoreCase = true)) {
                    try { exchange.responseBody.use { os -> os.write(payload) } } catch (_: Throwable) {}
                } else {
                    try { exchange.responseBody.close() } catch (_: Throwable) {}
                }
            }
        }
        server.start()
        val url = "http://127.0.0.1:${server.address.port}/video.mp4"
        val video = SwingVideoPlayerImpl()
        try {
            video.setMuted(true)
            video.enableOffscreenFrameCapture(true)
            video.setSource(url, MediaSourceOptions(seekOffsetSeconds = 1.5))
            video.play()

            var tries = 0
            while (tries < 140 && video.getPresentedFrameCount() < 2L) {
                Thread.sleep(25L)
                tries++
            }
            if (video.mediaPlayerForTest() != null) {
                expect(video.lastCreatedMediaOptionsForTest.contains(":http-reconnect")).toBe(false)
                expect(video.lastCreatedMediaOptionsForTest.none { it.startsWith(":network-caching=") }).toBe(true)
                val beforeSpurious = requestCount.get()

                // Spurious online -> online notification during healthy playback must NOT reopen media
                SwingVlcNetworkMonitor.notifyConnectivityForTest(true)
                video.flushCommandQueueForTest()
                Thread.sleep(100L)
                expect(video.isPlaying()).toBe(true)
                expect(requestCount.get()).toEqual(beforeSpurious)

                val beforeRecovery = requestCount.get()

                SwingVlcNetworkMonitor.notifyConnectivityForTest(false)
                SwingVlcNetworkMonitor.notifyConnectivityForTest(true)
                video.flushCommandQueueForTest()
                tries = 0
                while (tries < 140 && requestCount.get() <= beforeRecovery) {
                    Thread.sleep(25L)
                    tries++
                }
                expect(video.isPlaying()).toBe(true)
                expect(requestCount.get() > beforeRecovery).toBe(true)
                expect(video.lastCreatedMediaOptionsForTest.any { it.startsWith(":start-time=") }).toBe(true)

                video.pause()
                video.flushCommandQueueForTest()
                val beforePausedDrop = requestCount.get()
                MediaExtension.notifyNetworkConnectivityChanged(false)
                MediaExtension.notifyNetworkConnectivityChanged(true)
                video.flushCommandQueueForTest()
                expect(video.isPlaying()).toBe(false)
                expect(requestCount.get()).toEqual(beforePausedDrop)

                video.play()
                video.flushCommandQueueForTest()
                tries = 0
                while (tries < 140 && requestCount.get() <= beforePausedDrop) {
                    Thread.sleep(25L)
                    tries++
                }
                expect(video.isPlaying()).toBe(true)
                expect(requestCount.get() > beforePausedDrop).toBe(true)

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
            server.stop(0)
            httpExecutor.shutdownNow()
        }
    }

    it("testSwingNoSpuAndAudioTrackOptionsSequentialSwitchAndEofOrdering") {
        SwingMediaExtensionProvider.install()
        val path = resolveJvmTestMp4Path()
        val video = SwingVideoPlayerImpl()
        try {
            video.setMuted(true)
            video.enableOffscreenFrameCapture(true)
            video.setInternalSubtitlesEnabled(false)
            video.setPreloadMode(MediaPreloadMode.AUTO)
            video.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
            video.flushCommandQueueForTest()
            if (video.mediaPlayerForTest() != null) {
                expect(video.lastCreatedMediaOptionsForTest.contains(":no-spu")).toBe(true)
                video.selectAudioTrack("index:2")
                video.play()
                video.flushCommandQueueForTest()
                expect(video.lastCreatedMediaOptionsForTest.contains(":no-spu")).toBe(true)
                expect(video.lastCreatedMediaOptionsForTest.none { it.startsWith(":audio-track=") }).toBe(true)

                var tries = 0
                while (tries < 140 && video.getPresentedFrameCount() < 2L) {
                    Thread.sleep(25L)
                    tries++
                }
                if (video.getAudioTracks().isNotEmpty()) {
                    expect(video.getAudioTracks().any { it.isSelected }).toBe(true)
                }
                val callbackOrder = Collections.synchronizedList(mutableListOf<String>())
                var endedTime = -1.0
                video.setOnEnded {
                    endedTime = video.getCurrentTimeSeconds()
                    callbackOrder.add("ended")
                }
                video.setOnPlayingStateChanged { playing ->
                    callbackOrder.add("playing:$playing")
                }

                // Switch source while playing and trigger EOF near natural end.
                video.setSource(path, MediaSourceOptions(seekOffsetSeconds = 0.0))
                video.play()
                var readyTries = 0
                while (readyTries < 140 && (!video.isMediaReady() || video.getDurationSeconds() <= 0.0)) {
                    Thread.sleep(25L)
                    readyTries++
                }
                video.flushCommandQueueForTest()
                GenericUiThreading.flushAllQueues()
                expect(video.isPlaying()).toBe(true)
                val mp = video.mediaPlayerForTest()
                val adapter = video.eventAdapterForTest()
                if (mp != null) {
                    val dur = video.getDurationSeconds()
                    synchronized(callbackOrder) { callbackOrder.clear() }
                    video.updateDurationOverride(dur + 0.25)
                    video.seekTo((dur - 0.1).coerceAtLeast(0.0))
                    video.flushCommandQueueForTest()
                    adapter.finished(mp)
                    video.flushCommandQueueForTest()
                    GenericUiThreading.flushAllQueues()
                    expect(synchronized(callbackOrder) { callbackOrder.takeLast(2) }).toEqual(listOf("ended", "playing:false"))
                    expect(endedTime >= dur + 0.24).toBe(true)
                }
            }
        } finally {
            video.dispose()
        }
    }

    it("testSwingInPlaceStartPausedResumeWithoutHttpReopen") {
        SwingMediaExtensionProvider.install()
        val payload = File(resolveJvmTestMp4Path()).readBytes()
        val requestCount = java.util.concurrent.atomic.AtomicInteger(0)
        withSwingRangeHttpServer(
            payload = payload,
            onRequest = { requestCount.incrementAndGet() }
        ) { url ->
            val video = SwingVideoPlayerImpl()
            try {
                video.setMuted(true)
                video.enableOffscreenFrameCapture(true)
                video.setPreloadMode(MediaPreloadMode.AUTO)
                video.setSource(url, MediaSourceOptions(seekOffsetSeconds = 0.0))

                var tries = 0
                while (tries < 120 && (!video.isMediaReady() || video.mediaPlayerForTest()?.status()?.state() != State.PAUSED)) {
                    Thread.sleep(25L)
                    tries++
                }
                video.flushCommandQueueForTest()
                Thread.sleep(50L)
                video.flushCommandQueueForTest()
                if (video.mediaPlayerForTest() != null) {
                    expect(video.lastCreatedMediaOptionsForTest.contains(":start-paused")).toBe(true)
                    val requestsAfterPreload = requestCount.get()
                    val framesAfterPreload = video.getPresentedFrameCount()

                    video.play()
                    video.flushCommandQueueForTest()
                    tries = 0
                    while (tries < 120 && video.getPresentedFrameCount() <= framesAfterPreload) {
                        Thread.sleep(25L)
                        tries++
                    }
                    expect(video.isPlaying()).toBe(true)
                    expect(video.getPresentedFrameCount() > framesAfterPreload).toBe(true)
                    expect(video.lastCreatedMediaOptionsForTest.contains(":start-paused")).toBe(true)
                    expect(requestCount.get()).toEqual(requestsAfterPreload)
                }
            } finally {
                video.dispose()
            }
        }
    }

    it("testSwingDualAudioSecondaryTrackPersistsAcrossSeekAndReopenAndOutOfRangeIndexDoesNotSilence") {
        SwingMediaExtensionProvider.install()
        val bundle = buildSwingDualAudioMkv(clusterCount = 20)
        withSwingRangeHttpServer(
            payload = bundle.fullFile,
            urlPath = "/dual.mkv",
            contentType = "video/x-matroska"
        ) { url ->
            val video = SwingVideoPlayerImpl()
            try {
                val emittedTimes = Collections.synchronizedList(mutableListOf<Double>())
                video.setOnTimeUpdate { emittedTimes.add(it) }
                video.setMuted(true)
                video.setSource(url, MediaSourceOptions(seekOffsetSeconds = 0.0))
                video.play()

                var tries = 0
                while (tries < 160 && video.getAudioTracks().size < 2) {
                    Thread.sleep(25L)
                    tries++
                }
                if (video.mediaPlayerForTest() != null) {
                    expect(video.getAudioTracks().size >= 2).toBe(true)

                    // Out-of-range track selection must not silence active audio.
                    video.selectAudioTrack("index:2")
                    video.flushCommandQueueForTest()
                    expect(video.getAudioTracks().any { it.isSelected }).toBe(true)

                    // Select secondary audio track and verify it persists across seek + reopen.
                    video.selectAudioTrack("index:1")
                    video.flushCommandQueueForTest()
                    tries = 0
                    while (tries < 80 && video.getAudioTracks().getOrNull(1)?.isSelected != true) {
                        Thread.sleep(25L)
                        tries++
                    }
                    expect(video.getAudioTracks().getOrNull(1)?.isSelected).toBe(true)

                    synchronized(emittedTimes) { emittedTimes.clear() }
                    video.seekTo(5.0)
                    tries = 0
                    while (tries < 120 && synchronized(emittedTimes) { emittedTimes.none { it >= 3.5 } }) {
                        Thread.sleep(25L)
                        tries++
                    }
                    expect(video.getAudioTracks().getOrNull(1)?.isSelected).toBe(true)

                    // Trigger genuine offline -> online reopen and confirm track 1 stays selected.
                    SwingVlcNetworkMonitor.notifyConnectivityForTest(false)
                    SwingVlcNetworkMonitor.notifyConnectivityForTest(true)
                    video.flushCommandQueueForTest()
                    tries = 0
                    while (tries < 120 && video.getAudioTracks().getOrNull(1)?.isSelected != true) {
                        Thread.sleep(25L)
                        tries++
                    }
                    expect(video.getAudioTracks().getOrNull(1)?.isSelected).toBe(true)
                }
            } finally {
                video.dispose()
            }
        }
    }

    it("testSwingUnconditionalPausedUnpauseUnexpectedStopAndNativeLengthEof") {
        SwingMediaExtensionProvider.install()
        withSwingRangeHttpServer(
            payload = ByteArray(1024),
            urlPath = "/parity-stalled.mp4",
            chunkDelayMs = 60_000L
        ) { stalledUrl ->
            val video = SwingVideoPlayerImpl()
            try {
                val playingEvents = Collections.synchronizedList(mutableListOf<Boolean>())
                val errorEvents = Collections.synchronizedList(mutableListOf<String>())
                val endedOrder = Collections.synchronizedList(mutableListOf<String>())
                video.setOnPlayingStateChanged {
                    playingEvents.add(it)
                    endedOrder.add("playing:$it")
                }
                video.setOnError { errorEvents.add(it) }
                video.setOnEnded { endedOrder.add("ended") }
                video.setMuted(true)
                video.setPreloadMode(MediaPreloadMode.NONE)

                video.setSource(stalledUrl, MediaSourceOptions(seekOffsetSeconds = 0.0))
                video.play()
                video.flushCommandQueueForTest()
                var openTries = 0
                while (openTries < 50 && !video.isBuffering()) {
                    Thread.sleep(10L)
                    openTries++
                }
                video.flushCommandQueueForTest()
                GenericUiThreading.flushAllQueues()

                val mp = video.mediaPlayerForTest()
                val adapter = video.eventAdapterForTest()
                if (mp != null) {
                    expect(video.isPlaying()).toBe(true)

                    // PAUSED event while playingIntent && !stoppedIntent must unconditionally unpause and not emit false.
                    adapter.paused(mp)
                    video.flushCommandQueueForTest()
                    GenericUiThreading.flushAllQueues()
                    expect(video.isPlaying()).toBe(true)
                    expect(synchronized(playingEvents) { playingEvents.toList() }).toEqual(listOf(true))

                    // Forward timeChanged clears buffering even if playing() was missed/reordered.
                    adapter.buffering(mp, 20f)
                    adapter.lengthChanged(mp, 10_000L)
                    adapter.timeChanged(mp, 500L)
                    video.flushCommandQueueForTest()
                    GenericUiThreading.flushAllQueues()
                    expect(video.isBuffering()).toBe(false)

                    // Sub-50ms per-frame timeChanged increments accumulate cumulatively to clear buffering.
                    adapter.timeChanged(mp, 869L)
                    video.flushCommandQueueForTest()
                    adapter.buffering(mp, 20f)
                    video.flushCommandQueueForTest()
                    GenericUiThreading.flushAllQueues()
                    expect(video.isBuffering()).toBe(true)
                    for (tickMs in longArrayOf(876L, 915L, 916L, 955L)) {
                        adapter.timeChanged(mp, tickMs)
                    }
                    video.flushCommandQueueForTest()
                    GenericUiThreading.flushAllQueues()
                    expect(video.isBuffering()).toBe(false)

                    // Unexpected mid-stream STOPPED emits error + playing(false).
                    adapter.stopped(mp)
                    video.flushCommandQueueForTest()
                    GenericUiThreading.flushAllQueues()
                    expect(video.isPlaying()).toBe(false)
                    expect(synchronized(errorEvents) { errorEvents.toList() }).toEqual(listOf("libvlc playback stopped unexpectedly"))
                    expect(synchronized(playingEvents) { playingEvents.toList() }).toEqual(listOf(true, false))

                    // Near native EOF STOPPED with mismatched durationOverride emits ended BEFORE playing(false) and zero errors.
                    synchronized(errorEvents) { errorEvents.clear() }
                    video.setSource(stalledUrl, MediaSourceOptions(seekOffsetSeconds = 0.0, durationOverrideSeconds = 30.0))
                    video.play()
                    video.flushCommandQueueForTest()
                    adapter.lengthChanged(mp, 10_000L)
                    adapter.timeChanged(mp, 9_000L)
                    video.flushCommandQueueForTest()
                    GenericUiThreading.flushAllQueues()
                    synchronized(endedOrder) { endedOrder.clear() }
                    adapter.stopped(mp)
                    video.flushCommandQueueForTest()
                    GenericUiThreading.flushAllQueues()
                    expect(synchronized(errorEvents) { errorEvents.isEmpty() }).toBe(true)
                    expect(synchronized(endedOrder) { endedOrder.toList() }).toEqual(listOf("ended", "playing:false"))
                }
            } finally {
                video.dispose()
            }
        }
    }
}
