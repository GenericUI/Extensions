@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.concurrent.atomics.ExperimentalAtomicApi::class
)

package com.nexustools.genericui.ios

import com.nexustools.genericui.apple.AppleUniformTypeHelper
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.io.KNodeReadable
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.AVFoundation.AVAssetResourceLoader
import platform.AVFoundation.AVAssetResourceLoaderDelegateProtocol
import platform.AVFoundation.AVAssetResourceLoadingRequest
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.resourceLoader
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.dataWithBytes
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_queue_t
import platform.posix.FILE
import platform.posix.SEEK_SET
import platform.posix.fclose
import platform.posix.fflush
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.fwrite
import kotlin.concurrent.atomics.AtomicLong

/**
 * Retained [AVAssetResourceLoaderDelegateProtocol] bridging an asynchronous [KNodeReadable]
 * stream into `AVURLAsset` (`genericui-stream://media/<id>.<ext>`) by writing incoming chunks
 * to a temporary cache file and serving progressive random-access byte ranges to `AVPlayer`.
 *
 * The owning player ([IosVideoPlayerImpl] / [IosAudioPlayerImpl]) MUST keep a strong reference to
 * this delegate for the lifetime of the `AVPlayerItem` because `AVAssetResourceLoader` holds only
 * a weak delegate reference. Calling [dispose] aborts pending requests, closes the stream, and
 * removes the temporary file.
 */
class IosKNodeReadableResourceLoaderDelegate(
    private val readable: KNodeReadable,
    private val mimeType: String? = null,
    private val contentLength: Long? = null
) : NSObject(), AVAssetResourceLoaderDelegateProtocol {

    private val streamId: Long = nextStreamId.addAndFetch(1L)
    private val fileExtension: String = resolveFileExtension(mimeType)
    private val resolvedUti: String = resolveAppleUti(mimeType)

    val streamUrl: NSURL = NSURL.URLWithString("genericui-stream://media/$streamId.$fileExtension")
        ?: NSURL.URLWithString("genericui-stream://media/$streamId.mp4")!!

    val loaderQueue: dispatch_queue_t = dispatch_queue_create(
        "com.nexustools.genericui.ios.medialoader.$streamId",
        null
    )

    private val tempFilePath: String = run {
        val dir = NSTemporaryDirectory().trimEnd('/')
        "$dir/genericui_ios_stream_$streamId.$fileExtension"
    }

    private val lock = NSRecursiveLock()
    private val pendingRequests = mutableListOf<AVAssetResourceLoadingRequest>()
    private val disposables = mutableListOf<KNodeDisposable>()

    private var writeFp: CPointer<FILE>? = null
    private var readFp: CPointer<FILE>? = null
    private var bytesWritten: Long = 0L
    private var streamEnded: Boolean = false
    private var streamErrorMessage: String? = null
    private var started: Boolean = false

    @kotlin.concurrent.Volatile
    private var disposed: Boolean = false

    fun createPlayerItem(): AVPlayerItem {
        startIfNeeded()
        val asset = AVURLAsset.URLAssetWithURL(streamUrl, options = null)
        asset.resourceLoader.setDelegate(this, queue = loaderQueue)
        return AVPlayerItem.playerItemWithAsset(asset)
    }

    private fun startIfNeeded() {
        var shouldStart = false
        withLock {
            if (!started && !disposed) {
                started = true
                writeFp = fopen(tempFilePath, "wb")
                shouldStart = true
            }
        }
        if (!shouldStart) return

        disposables.add(
            readable.onEnd {
                markStreamCompleted(errorMessage = null)
            }
        )
        disposables.add(
            readable.onClose {
                markStreamCompleted(errorMessage = null)
            }
        )
        disposables.add(
            readable.onError { err ->
                markStreamCompleted(errorMessage = err.message ?: "KNodeReadable iOS stream error")
            }
        )
        disposables.add(
            readable.onData { buf ->
                val bytes = buf.toByteArray()
                if (bytes.isEmpty() || disposed) return@onData
                withLock {
                    if (disposed) return@withLock
                    val fp = writeFp ?: return@withLock
                    bytes.usePinned { pinned ->
                        var offset = 0
                        while (offset < bytes.size) {
                            val written = fwrite(
                                pinned.addressOf(offset),
                                1.convert(),
                                (bytes.size - offset).convert(),
                                fp
                            ).toInt()
                            if (written <= 0) break
                            offset += written
                        }
                    }
                    fflush(fp)
                    bytesWritten += bytes.size.toLong()
                }
                scheduleFulfill()
            }
        )
        if (readable.isEnded) {
            markStreamCompleted(errorMessage = null)
        }
        try {
            readable.resume()
        } catch (_: Throwable) {
        }
    }

    private fun markStreamCompleted(errorMessage: String?) {
        withLock {
            if (streamEnded) return@withLock
            streamEnded = true
            if (errorMessage != null && streamErrorMessage == null) {
                streamErrorMessage = errorMessage
            }
            writeFp?.let { fp ->
                try { fflush(fp) } catch (_: Throwable) {}
                try { fclose(fp) } catch (_: Throwable) {}
            }
            writeFp = null
        }
        scheduleFulfill()
    }

    private fun scheduleFulfill() {
        if (disposed) return
        dispatch_async(loaderQueue) {
            fulfillPendingRequests()
        }
    }

    @ObjCSignatureOverride
    override fun resourceLoader(
        resourceLoader: AVAssetResourceLoader,
        shouldWaitForLoadingOfRequestedResource: AVAssetResourceLoadingRequest
    ): Boolean {
        if (disposed) return false
        withLock {
            if (disposed) return false
            pendingRequests.add(shouldWaitForLoadingOfRequestedResource)
        }
        scheduleFulfill()
        return true
    }

    @ObjCSignatureOverride
    override fun resourceLoader(
        resourceLoader: AVAssetResourceLoader,
        didCancelLoadingRequest: AVAssetResourceLoadingRequest
    ) {
        withLock {
            pendingRequests.remove(didCancelLoadingRequest)
        }
    }

    private fun fulfillPendingRequests() {
        if (disposed) return
        val snapshot: List<AVAssetResourceLoadingRequest> = withLock {
            if (disposed) return@withLock emptyList()
            pendingRequests.toList()
        }
        if (snapshot.isEmpty()) return

        val completed = mutableListOf<AVAssetResourceLoadingRequest>()
        for (request in snapshot) {
            if (disposed || request.cancelled) {
                completed.add(request)
                continue
            }
            val currentErr = withLock { streamErrorMessage }
            val currentWritten = withLock { bytesWritten }
            val ended = withLock { streamEnded }
            if (currentErr != null && currentWritten == 0L) {
                val nsErr = NSError.errorWithDomain(
                    domain = "com.nexustools.genericui.media",
                    code = -1L,
                    userInfo = mapOf<Any?, Any?>("NSLocalizedDescription" to currentErr)
                )
                request.finishLoadingWithError(nsErr)
                completed.add(request)
                continue
            }

            request.contentInformationRequest?.let { infoReq ->
                infoReq.contentType = resolvedUti
                val knownTotal = if (ended) {
                    currentWritten
                } else {
                    contentLength?.takeIf { it > 0L } ?: 0L
                }
                if (knownTotal > 0L) {
                    infoReq.byteRangeAccessSupported = true
                    infoReq.contentLength = knownTotal
                } else {
                    infoReq.byteRangeAccessSupported = false
                }
            }

            val dataReq = request.dataRequest
            if (dataReq == null) {
                if (request.contentInformationRequest != null && (ended || (contentLength ?: 0L) > 0L)) {
                    request.finishLoading()
                    completed.add(request)
                }
                continue
            }

            val currentOffset = dataReq.currentOffset
            val requestedEnd = dataReq.requestedOffset + dataReq.requestedLength
            val readAllToEnd = dataReq.requestsAllDataToEndOfResource
            val available = (currentWritten - currentOffset).coerceAtLeast(0L)

            if (available > 0L) {
                val maxToRead = if (readAllToEnd) {
                    minOf(available, READ_CHUNK_LIMIT)
                } else {
                    minOf(available, (requestedEnd - currentOffset).coerceAtLeast(0L), READ_CHUNK_LIMIT)
                }.toInt()
                if (maxToRead > 0) {
                    val bytes = readRangeFromTempFile(currentOffset, maxToRead)
                    if (bytes != null && bytes.isNotEmpty()) {
                        val nsData = bytes.usePinned { pinned ->
                            NSData.dataWithBytes(pinned.addressOf(0), bytes.size.toULong())
                        }
                        dataReq.respondWithData(nsData)
                    }
                }
            }

            val updatedOffset = dataReq.currentOffset
            val latestWritten = withLock { bytesWritten }
            val latestEnded = withLock { streamEnded }
            val isSatisfied = if (readAllToEnd) {
                latestEnded && updatedOffset >= latestWritten
            } else {
                updatedOffset >= requestedEnd || (latestEnded && updatedOffset >= latestWritten)
            }
            if (isSatisfied) {
                request.finishLoading()
                completed.add(request)
            }
        }

        if (completed.isNotEmpty()) {
            withLock {
                pendingRequests.removeAll(completed.toSet())
            }
        }
    }

    private fun readRangeFromTempFile(offset: Long, count: Int): ByteArray? {
        if (disposed || count <= 0) return null
        return withLock {
            if (disposed) return@withLock null
            val fp = readFp ?: fopen(tempFilePath, "rb")?.also { readFp = it } ?: return@withLock null
            if (fseek(fp, offset.convert(), SEEK_SET) != 0) return@withLock null
            val out = ByteArray(count)
            val totalRead = out.usePinned { pinned ->
                var acc = 0
                while (acc < count) {
                    val n = fread(pinned.addressOf(acc), 1.convert(), (count - acc).convert(), fp).toInt()
                    if (n <= 0) break
                    acc += n
                }
                acc
            }
            if (totalRead <= 0) null else if (totalRead == count) out else out.copyOf(totalRead)
        }
    }

    fun dispose() {
        val toFinish: List<AVAssetResourceLoadingRequest>
        val toDispose: List<KNodeDisposable>
        withLock {
            if (disposed) return
            disposed = true
            toFinish = pendingRequests.toList()
            pendingRequests.clear()
            toDispose = disposables.toList()
            disposables.clear()
            writeFp?.let { fp ->
                try { fclose(fp) } catch (_: Throwable) {}
            }
            writeFp = null
            readFp?.let { fp ->
                try { fclose(fp) } catch (_: Throwable) {}
            }
            readFp = null
        }

        for (req in toFinish) {
            try {
                if (!req.cancelled && !req.finished) {
                    req.finishLoading()
                }
            } catch (_: Throwable) {
            }
        }
        for (d in toDispose) {
            try { d.dispose() } catch (_: Throwable) {}
        }
        try { readable.close() } catch (_: Throwable) {}
        try {
            if (NSFileManager.defaultManager.fileExistsAtPath(tempFilePath)) {
                NSFileManager.defaultManager.removeItemAtPath(tempFilePath, error = null)
            }
        } catch (_: Throwable) {
        }
    }

    private inline fun <T> withLock(block: () -> T): T {
        lock.lock()
        return try {
            block()
        } finally {
            lock.unlock()
        }
    }

    companion object {
        private const val READ_CHUNK_LIMIT: Long = 256L * 1024L
        private val nextStreamId = AtomicLong(0L)

        internal fun resolveAppleUti(mimeType: String?): String {
            val clean = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            if (clean.isNotEmpty()) {
                AppleUniformTypeHelper.identifierForMimeType(clean)?.let { return it }
                when (clean) {
                    "video/mp4", "audio/mp4", "application/mp4" -> return "public.mpeg-4"
                    "video/quicktime" -> return "com.apple.quicktime-movie"
                    "audio/mpeg", "audio/mp3" -> return "public.mp3"
                    "audio/aac", "audio/x-aac" -> return "public.aac-audio"
                    "audio/wav", "audio/x-wav", "audio/wave" -> return "com.microsoft.waveform-audio"
                    "audio/flac", "audio/x-flac" -> return "org.xiph.flac"
                }
            }
            return "public.data"
        }

        internal fun resolveFileExtension(mimeType: String?): String {
            val clean = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            if (clean.isNotEmpty()) {
                AppleUniformTypeHelper.extensionForMimeType(clean)?.takeIf { it.isNotBlank() }?.let { return it }
                when (clean) {
                    "video/mp4", "application/mp4" -> return "mp4"
                    "audio/mp4" -> return "m4a"
                    "video/quicktime" -> return "mov"
                    "audio/mpeg", "audio/mp3" -> return "mp3"
                    "audio/aac", "audio/x-aac" -> return "aac"
                    "audio/wav", "audio/x-wav", "audio/wave" -> return "wav"
                    "audio/flac", "audio/x-flac" -> return "flac"
                }
            }
            return "mp4"
        }
    }
}
