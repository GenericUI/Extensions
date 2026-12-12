package com.nexustools.genericui.web

/**
 * Opaque handle for an active browser `MediaSource` / `ManagedMediaSource` feeding session.
 */
internal interface WebMseStreamHandle {
    val objectUrl: String
    val isUpdating: Boolean
    fun appendChunk(bytes: ByteArray): Boolean
    fun endOfStream()
    fun close()
}

/**
 * Opaque handle for an active Service Worker `/__genericui_stream__/<id>` channel session.
 */
internal interface WebSwStreamHandle {
    val streamUrl: String
    fun sendChunk(bytes: ByteArray): Boolean
    fun sendEnd()
    fun sendError(message: String)
    fun close()
}

/**
 * HTML5 `<video>` / `<audio>` DOM media element bridge owned by `:extensions:media:media`.
 */
internal expect object WebMediaElementBridge {
    fun attachMediaElementListeners(element: WebDomElement)
    fun mediaCanPlayType(element: WebDomElement, mimeType: String): Boolean
    fun mediaLoad(
        element: WebDomElement,
        seekOffsetSeconds: Double = 0.0,
        primeInitialFrame: Boolean = false
    ): Boolean
    fun mediaPlay(element: WebDomElement, onRejected: ((String) -> Unit)? = null): Boolean
    fun mediaPause(element: WebDomElement): Boolean
    fun mediaSeekTo(element: WebDomElement, seconds: Double): Boolean
    fun mediaSetVolume(element: WebDomElement, volume: Float): Boolean
    fun mediaSetMuted(element: WebDomElement, muted: Boolean): Boolean
    fun mediaSetPlaybackRate(element: WebDomElement, rate: Float): Boolean

    fun isSafariBrowser(): Boolean
    fun isManagedMediaSourceAvailable(): Boolean
    fun isMseTypeSupported(mimeType: String): Boolean
    fun revokeObjectUrl(url: String)
    fun createBlobObjectUrl(chunks: List<ByteArray>, mimeType: String): String?
    fun openMediaSourceStream(
        element: WebDomElement,
        mimeType: String,
        onSourceOpen: () -> Unit,
        onUpdateEnd: () -> Unit,
        onError: (String) -> Unit
    ): WebMseStreamHandle?
    fun openServiceWorkerVirtualStream(
        streamId: String,
        mimeType: String,
        contentLength: Long?,
        onAck: () -> Unit,
        onPull: () -> Unit,
        onCancel: () -> Unit,
        onTimeoutOrFail: () -> Unit
    ): WebSwStreamHandle?
    fun installServiceWorkerStreamPluginIfInWorker()
}
