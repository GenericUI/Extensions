package com.nexustools.genericui.web

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.io.KNodeReadable

private val catchLogger = NullLogger("genericui:media")

/**
 * Streaming tier selected for a Web [KNodeReadable] playback source.
 */
internal enum class WebReadableStreamTier {
    MSE,
    SERVICE_WORKER,
    BLOB
}

internal enum class WebMp4Fragmentation {
    UNKNOWN,
    FRAGMENTED,
    NON_FRAGMENTED
}

/**
 * Shared 3-tier Web [KNodeReadable] streaming orchestrator used by both [WebVideoPlayerImpl]
 * and [WebAudioPlayerImpl]:
 * - Tier 1: `MediaSource` / `ManagedMediaSource` (with container sniffing & `SourceBuffer.updating` backpressure)
 * - Tier 2: Service Worker `/__genericui_stream__/<id>` virtual stream via `MessageChannel` (non-Safari)
 * - Tier 3: `Blob` + `URL.createObjectURL` universal fallback with guaranteed `URL.revokeObjectURL` cleanup
 */
internal class WebReadableMediaSession(
    private val element: WebDomElement,
    private val readable: KNodeReadable,
    private val explicitMimeType: String?,
    private val contentLength: Long?,
    private val options: MediaSourceOptions,
    private val applyResolvedSourceUrl: (url: String, options: MediaSourceOptions) -> Unit,
    private val onError: (String) -> Unit
) {
    private val streamId: String = "gstream-${++nextStreamSequence}"
    private val sniffChunks = mutableListOf<ByteArray>()
    private var sniffTotalBytes: Int = 0
    private val pendingQueue = ArrayDeque<ByteArray>()
    private var pendingQueueBytes: Int = 0
    private val blobChunks = mutableListOf<ByteArray>()

    private var activeTier: WebReadableStreamTier? = null
    private var mseHandle: WebMseStreamHandle? = null
    private var swHandle: WebSwStreamHandle? = null
    private var trackedObjectUrl: String? = null
    private var streamEnded: Boolean = false
    private var backpressurePaused: Boolean = false
    private var tierDecisionMade: Boolean = false
    private var disposed: Boolean = false
    private var resolvedMimeType: String = explicitMimeType?.trim()?.takeIf { it.isNotEmpty() }.orEmpty()

    private val disposables = mutableListOf<KNodeDisposable>()

    fun start() {
        disposables.add(
            readable.onEnd {
                if (disposed) return@onEnd
                streamEnded = true
                handleStreamEnded()
            }
        )
        disposables.add(
            readable.onClose {
                if (disposed || streamEnded) return@onClose
                streamEnded = true
                handleStreamEnded()
            }
        )
        disposables.add(
            readable.onError { err ->
                if (disposed) return@onError
                val msg = err.message ?: "Readable stream playback error"
                swHandle?.sendError(msg)
                onError(msg)
                dispose()
            }
        )
        disposables.add(
            readable.onData { buf ->
                if (disposed) return@onData
                val bytes = buf.toByteArray()
                if (bytes.isEmpty()) return@onData
                handleIncomingChunk(bytes)
            }
        )
        if (!disposed && !streamEnded && readable.isEnded) {
            streamEnded = true
            handleStreamEnded()
        }
        try {
            readable.resume()
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        }
    }

    private fun handleIncomingChunk(bytes: ByteArray) {
        if (!tierDecisionMade) {
            sniffChunks.add(bytes)
            sniffTotalBytes += bytes.size
            val combined = flattenChunks(sniffChunks, sniffTotalBytes)
            val mp4Frag = classifyMp4Container(combined)
            val readyToDecide = sniffTotalBytes >= SNIFF_LIMIT_BYTES ||
                mp4Frag != WebMp4Fragmentation.UNKNOWN ||
                (!isIsoBmffPrefix(combined) && sniffTotalBytes >= 16)
            if (readyToDecide) {
                try {
                    if (!backpressurePaused) {
                        backpressurePaused = true
                        readable.pause()
                    }
                } catch (caughtEx2: Throwable) {
                    if (caughtEx2 is CancellationException) throw caughtEx2
                    if (caughtEx2 is Error) throw caughtEx2
                    catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
                }
                decideAndStartTier(combined)
            }
            return
        }

        when (activeTier) {
            WebReadableStreamTier.MSE -> {
                enqueueMseChunk(bytes)
            }
            WebReadableStreamTier.SERVICE_WORKER -> {
                val sw = swHandle
                if (sw != null) {
                    if (pendingQueue.isNotEmpty()) {
                        enqueueWithBackpressure(bytes)
                    } else if (!sw.sendChunk(bytes)) {
                        enqueueWithBackpressure(bytes)
                    }
                } else {
                    blobChunks.add(bytes)
                }
            }
            WebReadableStreamTier.BLOB, null -> {
                blobChunks.add(bytes)
            }
        }
    }

    private fun handleStreamEnded() {
        if (!tierDecisionMade) {
            val combined = flattenChunks(sniffChunks, sniffTotalBytes)
            decideAndStartTier(combined)
        }
        when (activeTier) {
            WebReadableStreamTier.MSE -> flushMseQueue()
            WebReadableStreamTier.SERVICE_WORKER -> {
                if (pendingQueue.isEmpty()) {
                    swHandle?.sendEnd()
                }
            }
            WebReadableStreamTier.BLOB -> finalizeBlobTier()
            null -> {}
        }
    }

    private fun decideAndStartTier(initialBytes: ByteArray) {
        if (tierDecisionMade || disposed) return
        tierDecisionMade = true
        sniffChunks.clear()

        if (resolvedMimeType.isEmpty()) {
            resolvedMimeType = inferMimeTypeFromBytes(initialBytes, isAudioElement = element.tagName.equals("audio", ignoreCase = true))
        }

        val mseCompatible = isMseEligible(resolvedMimeType, initialBytes)
        if (WebBrowserDomBridge.isBrowserEnvironment && mseCompatible) {
            if (tryStartMseTier(initialBytes)) {
                return
            }
        }

        if (WebBrowserDomBridge.isBrowserEnvironment &&
            WebServiceWorkerClientBridge.isControlled() &&
            !WebMediaElementBridge.isSafariBrowser()
        ) {
            if (tryStartServiceWorkerTier(initialBytes)) {
                return
            }
        }

        startBlobTier(initialBytes)
    }

    private fun tryStartMseTier(initialBytes: ByteArray): Boolean {
        val mseMime = normalizeMseMimeType(resolvedMimeType)
        if (!WebMediaElementBridge.isMseTypeSupported(mseMime)) return false
        var handleRef: WebMseStreamHandle? = null
        val handle = WebMediaElementBridge.openMediaSourceStream(
            element = element,
            mimeType = mseMime,
            onSourceOpen = {
                if (!disposed) {
                    flushMseQueue()
                }
            },
            onUpdateEnd = {
                if (!disposed) {
                    flushMseQueue()
                }
            },
            onError = { errMsg ->
                if (!disposed) {
                    onError(errMsg)
                }
            }
        ) ?: return false
        handleRef = handle
        mseHandle = handleRef
        activeTier = WebReadableStreamTier.MSE
        trackedObjectUrl = handle.objectUrl
        element.setAttribute("data-stream-tier", "mse")
        if (initialBytes.isNotEmpty()) {
            pendingQueue.addLast(initialBytes)
            pendingQueueBytes += initialBytes.size
        }
        applyResolvedSourceUrl(handle.objectUrl, options)
        resumeReadableIfNeeded()
        return true
    }

    private fun enqueueMseChunk(bytes: ByteArray) {
        pendingQueue.addLast(bytes)
        pendingQueueBytes += bytes.size
        if (pendingQueueBytes >= HIGH_WATER_BYTES && !backpressurePaused) {
            backpressurePaused = true
            try { readable.pause() } catch (caughtEx3: Throwable) { if (caughtEx3 is CancellationException) throw caughtEx3; if (caughtEx3 is Error) throw caughtEx3; catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}") }
        }
        flushMseQueue()
    }

    private fun flushMseQueue() {
        val handle = mseHandle ?: return
        if (disposed || handle.isUpdating) return
        if (pendingQueue.isEmpty()) {
            if (streamEnded) {
                handle.endOfStream()
            } else {
                resumeReadableIfNeeded()
            }
            return
        }
        val next = pendingQueue.first()
        if (handle.appendChunk(next)) {
            pendingQueue.removeFirst()
            pendingQueueBytes = (pendingQueueBytes - next.size).coerceAtLeast(0)
            if (pendingQueueBytes <= LOW_WATER_BYTES) {
                resumeReadableIfNeeded()
            }
        }
    }

    private fun tryStartServiceWorkerTier(initialBytes: ByteArray): Boolean {
        val swBuffer = mutableListOf<ByteArray>()
        if (initialBytes.isNotEmpty()) {
            swBuffer.add(initialBytes)
        }
        activeTier = WebReadableStreamTier.SERVICE_WORKER
        element.setAttribute("data-stream-tier", "service-worker")
        var acked = false
        val handle = WebMediaElementBridge.openServiceWorkerVirtualStream(
            streamId = streamId,
            mimeType = resolvedMimeType.ifBlank { "application/octet-stream" },
            contentLength = contentLength,
            onAck = {
                if (disposed) return@openServiceWorkerVirtualStream
                acked = true
                val activeHandle = swHandle ?: return@openServiceWorkerVirtualStream
                for (part in swBuffer) {
                    activeHandle.sendChunk(part)
                }
                swBuffer.clear()
                while (pendingQueue.isNotEmpty()) {
                    val next = pendingQueue.removeFirst()
                    pendingQueueBytes = (pendingQueueBytes - next.size).coerceAtLeast(0)
                    activeHandle.sendChunk(next)
                }
                if (streamEnded) {
                    activeHandle.sendEnd()
                } else {
                    resumeReadableIfNeeded()
                }
                applyResolvedSourceUrl(activeHandle.streamUrl, options)
            },
            onPull = {
                if (disposed) return@openServiceWorkerVirtualStream
                val activeHandle = swHandle ?: return@openServiceWorkerVirtualStream
                while (pendingQueue.isNotEmpty()) {
                    val next = pendingQueue.removeFirst()
                    pendingQueueBytes = (pendingQueueBytes - next.size).coerceAtLeast(0)
                    activeHandle.sendChunk(next)
                }
                if (streamEnded) {
                    activeHandle.sendEnd()
                } else {
                    resumeReadableIfNeeded()
                }
            },
            onCancel = {
                if (!disposed) {
                    dispose()
                }
            },
            onTimeoutOrFail = {
                if (disposed || acked) return@openServiceWorkerVirtualStream
                swHandle = null
                val carry = mutableListOf<ByteArray>()
                carry.addAll(swBuffer)
                swBuffer.clear()
                while (pendingQueue.isNotEmpty()) {
                    val next = pendingQueue.removeFirst()
                    pendingQueueBytes = (pendingQueueBytes - next.size).coerceAtLeast(0)
                    carry.add(next)
                }
                startBlobTier(flattenChunks(carry, carry.sumOf { it.size }))
            }
        )
        if (handle == null) {
            activeTier = null
            return false
        }
        swHandle = handle
        return true
    }

    private fun enqueueWithBackpressure(bytes: ByteArray) {
        pendingQueue.addLast(bytes)
        pendingQueueBytes += bytes.size
        if (pendingQueueBytes >= HIGH_WATER_BYTES && !backpressurePaused) {
            backpressurePaused = true
            try { readable.pause() } catch (caughtEx4: Throwable) { if (caughtEx4 is CancellationException) throw caughtEx4; if (caughtEx4 is Error) throw caughtEx4; catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}") }
        }
    }

    private fun startBlobTier(initialBytes: ByteArray) {
        activeTier = WebReadableStreamTier.BLOB
        element.setAttribute("data-stream-tier", "blob")
        if (initialBytes.isNotEmpty()) {
            blobChunks.add(initialBytes)
        }
        if (streamEnded) {
            finalizeBlobTier()
        } else {
            resumeReadableIfNeeded()
        }
    }

    private fun finalizeBlobTier() {
        if (disposed) return
        val total = blobChunks.sumOf { it.size }
        val resolvedMime = resolvedMimeType.ifBlank { "application/octet-stream" }
        val url = if (WebBrowserDomBridge.isBrowserEnvironment) {
            WebMediaElementBridge.createBlobObjectUrl(blobChunks, resolvedMime)
        } else {
            val allBytes = flattenChunks(blobChunks, total)
            if (allBytes.isNotEmpty() && allBytes.size <= 4 * 1024 * 1024) {
                DataUrlCodec.encodeBytes(allBytes, resolvedMime)
            } else {
                "blob:genericui-headless/$streamId"
            }
        }
        blobChunks.clear()
        if (!url.isNullOrBlank()) {
            trackedObjectUrl = url
            applyResolvedSourceUrl(url, options)
        } else {
            onError("Failed to create Blob object URL for media stream")
        }
    }

    private fun resumeReadableIfNeeded() {
        if (backpressurePaused && !disposed && !streamEnded) {
            backpressurePaused = false
            try {
                readable.resume()
            } catch (caughtEx5: Throwable) {
                if (caughtEx5 is CancellationException) throw caughtEx5
                if (caughtEx5 is Error) throw caughtEx5
                catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}")
            }
        }
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        for (disp in disposables) {
            try { disp.dispose() } catch (caughtEx6: Throwable) { if (caughtEx6 is CancellationException) throw caughtEx6; if (caughtEx6 is Error) throw caughtEx6; catchLogger.debug("Recovered exception: ${caughtEx6.message ?: caughtEx6}") }
        }
        disposables.clear()
        sniffChunks.clear()
        pendingQueue.clear()
        pendingQueueBytes = 0
        blobChunks.clear()
        try { mseHandle?.close() } catch (caughtEx7: Throwable) { if (caughtEx7 is CancellationException) throw caughtEx7; if (caughtEx7 is Error) throw caughtEx7; catchLogger.debug("Recovered exception: ${caughtEx7.message ?: caughtEx7}") }
        mseHandle = null
        try { swHandle?.close() } catch (caughtEx8: Throwable) { if (caughtEx8 is CancellationException) throw caughtEx8; if (caughtEx8 is Error) throw caughtEx8; catchLogger.debug("Recovered exception: ${caughtEx8.message ?: caughtEx8}") }
        swHandle = null
        trackedObjectUrl?.let { url ->
            WebMediaElementBridge.revokeObjectUrl(url)
        }
        trackedObjectUrl = null
        try { readable.close() } catch (caughtEx9: Throwable) { if (caughtEx9 is CancellationException) throw caughtEx9; if (caughtEx9 is Error) throw caughtEx9; catchLogger.debug("Recovered exception: ${caughtEx9.message ?: caughtEx9}") }
    }

    companion object {
        private const val SNIFF_LIMIT_BYTES: Int = 64 * 1024
        private const val HIGH_WATER_BYTES: Int = 256 * 1024
        private const val LOW_WATER_BYTES: Int = 128 * 1024
        private var nextStreamSequence: Long = 0L

        internal fun flattenChunks(chunks: List<ByteArray>, totalSize: Int): ByteArray {
            if (chunks.isEmpty() || totalSize <= 0) return ByteArray(0)
            if (chunks.size == 1) return chunks[0]
            val out = ByteArray(totalSize)
            var offset = 0
            for (part in chunks) {
                part.copyInto(out, destinationOffset = offset)
                offset += part.size
            }
            return out
        }

        internal fun isIsoBmffPrefix(bytes: ByteArray): Boolean {
            if (bytes.size < 8) return false
            val boxType = readAscii4(bytes, 4)
            return boxType == "ftyp" || boxType == "moov" || boxType == "moof" || boxType == "styp"
        }

        internal fun classifyMp4Container(bytes: ByteArray): WebMp4Fragmentation {
            if (!isIsoBmffPrefix(bytes)) return WebMp4Fragmentation.UNKNOWN
            var offset = 0
            while (offset + 8 <= bytes.size) {
                val rawSize = readUInt32Be(bytes, offset)
                val boxType = readAscii4(bytes, offset + 4)
                var headerSize = 8
                var boxSize = rawSize
                if (rawSize == 1L) {
                    if (offset + 16 > bytes.size) break
                    boxSize = readUInt64Be(bytes, offset + 8)
                    headerSize = 16
                } else if (rawSize == 0L) {
                    boxSize = (bytes.size - offset).toLong()
                }
                if (boxSize < headerSize.toLong()) break
                val boxEndLong = offset.toLong() + boxSize
                val payloadStart = offset + headerSize
                if (boxType == "moof") {
                    return WebMp4Fragmentation.FRAGMENTED
                }
                if (boxType == "mdat") {
                    // mdat before moov indicates non-fragmented progressive/non-faststart MP4
                    return WebMp4Fragmentation.NON_FRAGMENTED
                }
                if (boxType == "moov") {
                    val scanEnd = minOf(boxEndLong, bytes.size.toLong()).toInt()
                    if (moovContainsBox(bytes, payloadStart, scanEnd, "mvex")) {
                        return WebMp4Fragmentation.FRAGMENTED
                    }
                    if (boxEndLong <= bytes.size.toLong()) {
                        return WebMp4Fragmentation.NON_FRAGMENTED
                    }
                    return WebMp4Fragmentation.UNKNOWN
                }
                if (boxEndLong > bytes.size.toLong()) break
                offset = boxEndLong.toInt()
            }
            return WebMp4Fragmentation.UNKNOWN
        }

        private fun moovContainsBox(bytes: ByteArray, start: Int, end: Int, targetType: String): Boolean {
            var offset = start
            while (offset + 8 <= end) {
                val rawSize = readUInt32Be(bytes, offset)
                val type = readAscii4(bytes, offset + 4)
                if (type == targetType) return true
                var headerSize = 8
                var boxSize = rawSize
                if (rawSize == 1L) {
                    if (offset + 16 > end) break
                    boxSize = readUInt64Be(bytes, offset + 8)
                    headerSize = 16
                }
                if (boxSize < headerSize.toLong()) break
                val next = offset.toLong() + boxSize
                if (next <= offset.toLong() || next > end.toLong()) break
                offset = next.toInt()
            }
            return false
        }

        internal fun isMseEligible(mimeType: String, initialBytes: ByteArray): Boolean {
            val baseMime = mimeType.substringBefore(';').trim().lowercase()
            if (baseMime.isEmpty()) return false
            return when {
                baseMime == "video/webm" || baseMime == "audio/webm" -> true
                baseMime == "audio/mpeg" || baseMime == "audio/mp3" -> true
                baseMime == "audio/aac" || baseMime == "audio/mp4" -> {
                    if (isIsoBmffPrefix(initialBytes)) {
                        classifyMp4Container(initialBytes) == WebMp4Fragmentation.FRAGMENTED
                    } else {
                        true
                    }
                }
                baseMime == "video/mp4" -> {
                    classifyMp4Container(initialBytes) == WebMp4Fragmentation.FRAGMENTED
                }
                else -> false
            }
        }

        internal fun normalizeMseMimeType(mimeType: String): String {
            val trimmed = mimeType.trim()
            val lower = trimmed.lowercase()
            if (lower == "video/mp4" && !lower.contains("codecs=")) {
                return "video/mp4; codecs=\"avc1.42E01E, mp4a.40.2\""
            }
            if (lower == "video/webm" && !lower.contains("codecs=")) {
                return "video/webm; codecs=\"vp8, vorbis\""
            }
            return trimmed
        }

        internal fun inferMimeTypeFromBytes(bytes: ByteArray, isAudioElement: Boolean): String {
            if (bytes.size >= 4 &&
                bytes[0] == 0x1A.toByte() &&
                bytes[1] == 0x45.toByte() &&
                bytes[2] == 0xDF.toByte() &&
                bytes[3] == 0xA3.toByte()
            ) {
                return if (isAudioElement) "audio/webm" else "video/webm"
            }
            if (bytes.size >= 8 && readAscii4(bytes, 4) == "ftyp") {
                return if (isAudioElement) "audio/mp4" else "video/mp4"
            }
            if (bytes.size >= 3 &&
                bytes[0] == 'I'.code.toByte() &&
                bytes[1] == 'D'.code.toByte() &&
                bytes[2] == '3'.code.toByte()
            ) {
                return "audio/mpeg"
            }
            if (bytes.size >= 2 &&
                bytes[0] == 0xFF.toByte() &&
                (bytes[1].toInt() and 0xE0) == 0xE0
            ) {
                val b1 = bytes[1].toInt() and 0xFF
                val layer = (b1 ushr 1) and 0x03
                return if (layer == 0) "audio/aac" else "audio/mpeg"
            }
            if (bytes.size >= 4 && readAscii4(bytes, 0) == "OggS") {
                return "audio/ogg"
            }
            if (bytes.size >= 12 && readAscii4(bytes, 0) == "RIFF" && readAscii4(bytes, 8) == "WAVE") {
                return "audio/wav"
            }
            if (bytes.size >= 4 && readAscii4(bytes, 0) == "fLaC") {
                return "audio/flac"
            }
            return if (isAudioElement) "audio/mpeg" else "video/mp4"
        }

        private fun readAscii4(bytes: ByteArray, offset: Int): String {
            val chars = CharArray(4)
            for (i in 0 until 4) {
                chars[i] = (bytes[offset + i].toInt() and 0xFF).toChar()
            }
            return chars.concatToString()
        }

        private fun readUInt32Be(bytes: ByteArray, offset: Int): Long =
            ((bytes[offset].toLong() and 0xFFL) shl 24) or
                ((bytes[offset + 1].toLong() and 0xFFL) shl 16) or
                ((bytes[offset + 2].toLong() and 0xFFL) shl 8) or
                (bytes[offset + 3].toLong() and 0xFFL)

        private fun readUInt64Be(bytes: ByteArray, offset: Int): Long {
            var v = 0L
            for (i in 0 until 8) {
                v = (v shl 8) or (bytes[offset + i].toLong() and 0xFFL)
            }
            return v
        }
    }
}
