package com.nexustools.genericui.web

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

private val catchLogger = NullLogger("genericui:media")

internal actual object WebMediaElementBridge {

    actual fun attachMediaElementListeners(element: WebDomElement) {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return
        val peer: dynamic = WebBrowserDomBridge.unwrapBrowserElement(element) ?: return
        if ((peer.__genericUiMediaAttached as? Boolean) == true) return
        peer.__genericUiMediaAttached = true
        peer.addEventListener("play", { _: dynamic ->
            WebBrowserDomBridge.dispatchBrowserElementEvent(element, "play", null)
        })
        peer.addEventListener("playing", { _: dynamic ->
            WebBrowserDomBridge.dispatchBrowserElementEvent(element, "playing", null)
        })
        peer.addEventListener("pause", { _: dynamic ->
            WebBrowserDomBridge.dispatchBrowserElementEvent(element, "pause", null)
        })
        peer.addEventListener("ended", { _: dynamic ->
            WebBrowserDomBridge.dispatchBrowserElementEvent(element, "ended", null)
        })
        peer.addEventListener("waiting", { _: dynamic ->
            WebBrowserDomBridge.dispatchBrowserElementEvent(element, "waiting", null)
        })
        peer.addEventListener("stalled", { _: dynamic ->
            WebBrowserDomBridge.dispatchBrowserElementEvent(element, "stalled", null)
        })
        val syncBufferedRanges = { dispatchProgress: Boolean ->
            val buffered: dynamic = peer.buffered
            val len = (buffered?.length as? Number)?.toInt() ?: 0
            if (len > 0) {
                val rangesBuilder = StringBuilder()
                var maxEnd = 0.0
                for (i in 0 until len) {
                    val startSec = ((buffered.start(i) as? Number)?.toDouble() ?: 0.0).coerceAtLeast(0.0)
                    val endSec = ((buffered.end(i) as? Number)?.toDouble() ?: 0.0).coerceAtLeast(startSec)
                    if (!startSec.isNaN() && !endSec.isNaN() && endSec > startSec) {
                        if (rangesBuilder.isNotEmpty()) rangesBuilder.append(',')
                        rangesBuilder.append(startSec).append('-').append(endSec)
                        if (endSec > maxEnd) maxEnd = endSec
                    }
                }
                val rangesStr = rangesBuilder.toString()
                if (rangesStr.isNotEmpty()) {
                    element.setAttribute("data-buffered-ranges", rangesStr)
                    element.setAttribute("data-buffered-time", maxEnd.toString())
                }
                if (dispatchProgress && !maxEnd.isNaN() && maxEnd >= 0.0) {
                    WebBrowserDomBridge.dispatchBrowserElementEvent(element, "progress", maxEnd)
                }
            }
        }
        peer.addEventListener("canplay", { _: dynamic ->
            syncBufferedRanges(false)
            WebBrowserDomBridge.dispatchBrowserElementEvent(element, "canplay", null)
        })
        peer.addEventListener("loadeddata", { _: dynamic ->
            syncBufferedRanges(false)
            WebBrowserDomBridge.dispatchBrowserElementEvent(element, "loadeddata", null)
        })
        peer.addEventListener("seeked", { _: dynamic ->
            syncBufferedRanges(false)
            WebBrowserDomBridge.dispatchBrowserElementEvent(element, "seeked", null)
        })
        peer.addEventListener("timeupdate", { _: dynamic ->
            syncBufferedRanges(false)
            val ct = (peer.currentTime as? Number)?.toDouble() ?: 0.0
            if (!ct.isNaN() && ct >= 0.0) {
                element.setAttribute("data-current-time", ct.toString())
                WebBrowserDomBridge.dispatchBrowserElementEvent(element, "timeupdate", ct)
            }
        })
        val syncDuration = {
            val dur = (peer.duration as? Number)?.toDouble() ?: 0.0
            if (!dur.isNaN() && dur.isFinite() && dur > 0.0) {
                element.setAttribute("data-duration", dur.toString())
                WebBrowserDomBridge.dispatchBrowserElementEvent(element, "durationchange", dur)
            }
        }
        peer.addEventListener("durationchange", { _: dynamic -> syncDuration() })
        peer.addEventListener("loadedmetadata", { _: dynamic ->
            syncDuration()
            syncBufferedRanges(false)
            WebBrowserDomBridge.dispatchBrowserElementEvent(element, "loadedmetadata", null)
        })
        peer.addEventListener("progress", { _: dynamic ->
            syncBufferedRanges(true)
        })
        peer.addEventListener("error", { _: dynamic ->
            val errCode = (peer.error?.code as? Number)?.toInt()
            val errMsg = (peer.error?.message as? String)?.takeIf { it.isNotBlank() }
                ?: if (errCode != null) "MediaError code $errCode" else "Media playback error"
            WebBrowserDomBridge.dispatchBrowserElementEvent(element, "error", errMsg)
        })
    }

    actual fun mediaCanPlayType(element: WebDomElement, mimeType: String): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        val tag = if (element.tagName.equals("audio", ignoreCase = true)) "audio" else "video"
        val peer: dynamic = WebBrowserDomBridge.unwrapBrowserElement(element)
            ?: if (js("typeof document !== 'undefined'") as Boolean) {
                js("document").createElement(tag)
            } else {
                null
            }
        if (peer == null || !(js("typeof Object !== 'undefined'") as Boolean)) return false
        val hasMethod: Boolean = (peer.canPlayType != null && peer.canPlayType != undefined)
        if (!hasMethod) return false
        val res = (peer.canPlayType(mimeType) as? String)?.trim()?.lowercase().orEmpty()
        return res == "probably" || res == "maybe"
    }

    actual fun mediaLoad(
        element: WebDomElement,
        seekOffsetSeconds: Double,
        primeInitialFrame: Boolean
    ): Boolean {
        element.removeAttribute("data-last-seek-sec")
        val preloadAttr = element.getAttribute("preload")?.trim()?.lowercase()
        if (preloadAttr != "none") {
            element.setAttribute("preload", preloadAttr ?: "auto")
        }
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return WebBrowserDomBridge.withBrowserPeer(element) { rawPeer ->
            val peer: dynamic = rawPeer ?: return@withBrowserPeer false
            val peerPreload = ((peer.getAttribute?.invoke("preload") as? String) ?: (peer.preload as? String))
                .orEmpty().trim().lowercase()
            if (peerPreload != "none") {
                peer.preload = "auto"
            }
            if (peer.load != null && peer.load != undefined) {
                peer.load()
            }
            val isVideo = element.tagName.equals("video", ignoreCase = true) ||
                ((peer.tagName as? String)?.equals("video", ignoreCase = true) == true)
            val applySeek = {
                try {
                    if (seekOffsetSeconds > 0.0) {
                        peer.currentTime = seekOffsetSeconds
                    } else if (
                        primeInitialFrame &&
                        isVideo &&
                        (peer.paused as? Boolean) != false &&
                        peerPreload != "none"
                    ) {
                        peer.currentTime = 0.001
                    }
                } catch (e: Throwable) {
                    if (e is CancellationException) throw e
                    if (e is Error) throw e
                    WebBrowserDomBridge.dispatchBrowserElementEvent(
                        element,
                        "error",
                        e.message ?: "Failed to seek during media load"
                    )
                }
            }
            val readyState = (peer.readyState as? Number)?.toInt() ?: 0
            if (readyState >= 1) {
                applySeek()
            } else {
                var applied = false
                var listener: dynamic = null
                listener = { _: dynamic ->
                    if (!applied) {
                        applied = true
                        peer.removeEventListener("loadedmetadata", listener)
                        applySeek()
                    }
                }
                peer.addEventListener("loadedmetadata", listener)
            }
            true
        }
    }

    actual fun mediaPlay(element: WebDomElement, onRejected: ((String) -> Unit)?): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return WebBrowserDomBridge.withBrowserPeer(element) { rawPeer ->
            val peer: dynamic = rawPeer ?: return@withBrowserPeer false
            if (peer.play == null || peer.play == undefined) return@withBrowserPeer false
            try {
                val promise: dynamic = peer.play()
                if (promise != null && promise.catch != null && promise.catch != undefined) {
                    promise.catch({ err: dynamic ->
                        val errName = (err?.name as? String).orEmpty()
                        val msg = (err?.message as? String) ?: err?.toString() ?: "Playback blocked"
                        val isAbort = errName == "AbortError" ||
                            msg.contains("AbortError", ignoreCase = true) ||
                            msg.contains("interrupted by a call to pause", ignoreCase = true) ||
                            msg.contains("interrupted by a new load request", ignoreCase = true)
                        if (!isAbort) {
                            onRejected?.invoke(msg)
                        }
                    })
                }
                true
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                if (e is Error) throw e
                onRejected?.invoke(e.message ?: "Playback failed")
                false
            }
        }
    }

    actual fun mediaPause(element: WebDomElement): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return WebBrowserDomBridge.withBrowserPeer(element) { rawPeer ->
            val peer: dynamic = rawPeer ?: return@withBrowserPeer false
            if (peer.pause == null || peer.pause == undefined) return@withBrowserPeer false
            peer.pause()
            true
        }
    }

    actual fun mediaSeekTo(element: WebDomElement, seconds: Double): Boolean {
        val clamped = seconds.coerceAtLeast(0.0)
        element.setAttribute("data-last-seek-sec", clamped.toString())
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return WebBrowserDomBridge.withBrowserPeer(element) { rawPeer ->
            val peer: dynamic = rawPeer ?: return@withBrowserPeer false
            val readyState = (peer.readyState as? Number)?.toInt() ?: 0
            if (readyState >= 1) {
                peer.currentTime = clamped
            } else {
                var applied = false
                var listener: dynamic = null
                listener = { _: dynamic ->
                    if (!applied) {
                        applied = true
                        peer.removeEventListener("loadedmetadata", listener)
                        peer.currentTime = clamped
                    }
                }
                peer.addEventListener("loadedmetadata", listener)
            }
            true
        }
    }

    actual fun mediaSetVolume(element: WebDomElement, volume: Float): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return WebBrowserDomBridge.withBrowserPeer(element) { rawPeer ->
            val peer: dynamic = rawPeer ?: return@withBrowserPeer false
            peer.volume = volume.coerceIn(0f, 1f).toDouble()
            true
        }
    }

    actual fun mediaSetMuted(element: WebDomElement, muted: Boolean): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return WebBrowserDomBridge.withBrowserPeer(element) { rawPeer ->
            val peer: dynamic = rawPeer ?: return@withBrowserPeer false
            peer.muted = muted
            true
        }
    }

    actual fun mediaSetPlaybackRate(element: WebDomElement, rate: Float): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return WebBrowserDomBridge.withBrowserPeer(element) { rawPeer ->
            val peer: dynamic = rawPeer ?: return@withBrowserPeer false
            peer.playbackRate = rate.coerceIn(0.25f, 4f).toDouble()
            true
        }
    }

    private fun byteArrayToUint8Array(bytes: ByteArray, copyForTransfer: Boolean = false): dynamic {
        val raw: dynamic = bytes
        return if (copyForTransfer) {
            js("new Uint8Array(raw.buffer.slice(raw.byteOffset, raw.byteOffset + raw.byteLength))")
        } else {
            js("new Uint8Array(raw.buffer, raw.byteOffset, raw.byteLength)")
        }
    }

    actual fun isSafariBrowser(): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return js(
            "(function(){ var ua = (typeof navigator !== 'undefined' && navigator.userAgent) ? navigator.userAgent : ''; " +
                "return /Safari/i.test(ua) && !/Chrome|Chromium|CriOS|Edg|OPR|Firefox|FxiOS/i.test(ua); })()"
        ) as Boolean
    }

    actual fun isManagedMediaSourceAvailable(): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return js("typeof window !== 'undefined' && typeof window.ManagedMediaSource !== 'undefined'") as Boolean
    }

    actual fun isMseTypeSupported(mimeType: String): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment || mimeType.isBlank()) return false
        return try {
            val hasManaged = isManagedMediaSourceAvailable()
            if (hasManaged) {
                val managed: dynamic = js("window.ManagedMediaSource")
                if ((managed.isTypeSupported(mimeType) as? Boolean) == true) return true
            }
            if (js("typeof window !== 'undefined' && typeof window.MediaSource !== 'undefined'") as Boolean) {
                val ms: dynamic = js("window.MediaSource")
                (ms.isTypeSupported(mimeType) as? Boolean) == true
            } else {
                false
            }
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
            false
        }
    }

    actual fun revokeObjectUrl(url: String) {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return
        if (!url.startsWith("blob:", ignoreCase = true)) return
        try {
            val u = url
            js("if (typeof URL !== 'undefined' && typeof URL.revokeObjectURL === 'function') { URL.revokeObjectURL(u); }")
        } catch (caughtEx2: Throwable) {
            if (caughtEx2 is CancellationException) throw caughtEx2
            if (caughtEx2 is Error) throw caughtEx2
            catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
        }
    }

    actual fun createBlobObjectUrl(chunks: List<ByteArray>, mimeType: String): String? {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return null
        return try {
            val parts: dynamic = js("[]")
            for (chunk in chunks) {
                if (chunk.isNotEmpty()) {
                    parts.push(byteArrayToUint8Array(chunk, copyForTransfer = false))
                }
            }
            val resolvedMime = mimeType.ifBlank { "application/octet-stream" }
            val blob: dynamic = js("new Blob(parts, { type: resolvedMime })")
            js("URL.createObjectURL(blob)") as? String
        } catch (caughtEx3: Throwable) {
            if (caughtEx3 is CancellationException) throw caughtEx3
            if (caughtEx3 is Error) throw caughtEx3
            catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
            null
        }
    }

    actual fun openMediaSourceStream(
        element: WebDomElement,
        mimeType: String,
        onSourceOpen: () -> Unit,
        onUpdateEnd: () -> Unit,
        onError: (String) -> Unit
    ): WebMseStreamHandle? {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return null
        return try {
            val useManaged = isManagedMediaSourceAvailable() &&
                ((js("window.ManagedMediaSource.isTypeSupported(mimeType)") as? Boolean) == true)
            val ms: dynamic = if (useManaged) {
                WebBrowserDomBridge.withBrowserPeer(element) { rawPeer ->
                    val peer: dynamic = rawPeer
                    if (peer != null) {
                        peer.disableRemotePlayback = true
                    }
                }
                element.setAttribute("disableremoteplayback", "")
                js("new window.ManagedMediaSource()")
            } else if (js("typeof window !== 'undefined' && typeof window.MediaSource !== 'undefined'") as Boolean) {
                js("new window.MediaSource()")
            } else {
                return null
            }
            val url = (js("URL.createObjectURL(ms)") as? String) ?: return null
            var sourceBuffer: dynamic = null
            var closed = false
            val onOpenCb = { _: dynamic ->
                if (!closed) {
                    try {
                        sourceBuffer = ms.addSourceBuffer(mimeType)
                        sourceBuffer.addEventListener("updateend", { _: dynamic ->
                            if (!closed) onUpdateEnd()
                        })
                        sourceBuffer.addEventListener("error", { _: dynamic ->
                            if (!closed) onError("MSE SourceBuffer error")
                        })
                        onSourceOpen()
                    } catch (t: Throwable) {
                        if (t is CancellationException) throw t
                        if (t is Error) throw t
                        onError(t.message ?: "Failed to create MSE SourceBuffer for $mimeType")
                    }
                }
            }
            ms.addEventListener("sourceopen", onOpenCb)
            object : WebMseStreamHandle {
                override val objectUrl: String = url
                override val isUpdating: Boolean
                    get() = (sourceBuffer?.updating as? Boolean) == true

                override fun appendChunk(bytes: ByteArray): Boolean {
                    val sb = sourceBuffer ?: return false
                    if (closed || (sb.updating as? Boolean) == true) return false
                    return try {
                        sb.appendBuffer(byteArrayToUint8Array(bytes, copyForTransfer = false))
                        true
                    } catch (t: Throwable) {
                        if (t is CancellationException) throw t
                        if (t is Error) throw t
                        onError(t.message ?: "MSE appendBuffer failed")
                        false
                    }
                }

                override fun endOfStream() {
                    if (closed) return
                    try {
                        if ((ms.readyState as? String) == "open" && (sourceBuffer?.updating as? Boolean) != true) {
                            ms.endOfStream()
                        }
                    } catch (caughtEx4: Throwable) {
                        if (caughtEx4 is CancellationException) throw caughtEx4
                        if (caughtEx4 is Error) throw caughtEx4
                        catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}")
                    }
                }

                override fun close() {
                    if (closed) return
                    closed = true
                    try {
                        if ((ms.readyState as? String) == "open") {
                            ms.endOfStream()
                        }
                    } catch (caughtEx5: Throwable) {
                        if (caughtEx5 is CancellationException) throw caughtEx5
                        if (caughtEx5 is Error) throw caughtEx5
                        catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}")
                    }
                    sourceBuffer = null
                    revokeObjectUrl(url)
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            onError(t.message ?: "Failed to initialize MediaSource")
            null
        }
    }

    actual fun openServiceWorkerVirtualStream(
        streamId: String,
        mimeType: String,
        contentLength: Long?,
        onAck: () -> Unit,
        onPull: () -> Unit,
        onCancel: () -> Unit,
        onTimeoutOrFail: () -> Unit
    ): WebSwStreamHandle? {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return null
        val controller: dynamic = js("(typeof navigator !== 'undefined' && navigator.serviceWorker) ? navigator.serviceWorker.controller : null")
            ?: return null
        return try {
            val streamPath = "/__genericui_stream__/$streamId"
            val channel: dynamic = js("new MessageChannel()")
            val port1: dynamic = channel.port1
            val port2: dynamic = channel.port2
            var acked = false
            var closed = false
            val timerId = WebBrowserDomBridge.setTimeoutId(180) {
                if (!acked && !closed) {
                    closed = true
                    try { port1.close() } catch (caughtEx6: Throwable) { if (caughtEx6 is CancellationException) throw caughtEx6; if (caughtEx6 is Error) throw caughtEx6; catchLogger.debug("Recovered exception: ${caughtEx6.message ?: caughtEx6}") }
                    onTimeoutOrFail()
                }
            }
            port1.onmessage = { ev: dynamic ->
                if (!closed) {
                    val msgType = ev?.data?.type as? String
                    when (msgType) {
                        "__genericui_stream_ack__" -> {
                            if (!acked) {
                                acked = true
                                WebBrowserDomBridge.clearTimeoutId(timerId)
                                onAck()
                            }
                        }
                        "pull" -> onPull()
                        "cancel" -> onCancel()
                    }
                }
            }
            val meta: dynamic = js("({})")
            meta.type = "__genericui_stream_open__"
            meta.streamId = streamId
            meta.url = streamPath
            meta.mimeType = mimeType.ifBlank { "application/octet-stream" }
            if (contentLength != null && contentLength > 0L) {
                meta.contentLength = contentLength.toDouble()
            }
            controller.postMessage(meta, js("[port2]"))
            object : WebSwStreamHandle {
                override val streamUrl: String = streamPath

                override fun sendChunk(bytes: ByteArray): Boolean {
                    if (closed) return false
                    return try {
                        val u8 = byteArrayToUint8Array(bytes, copyForTransfer = true)
                        val payload: dynamic = js("({})")
                        payload.type = "chunk"
                        payload.data = u8
                        port1.postMessage(payload, js("[u8.buffer]"))
                        true
                    } catch (caughtEx7: Throwable) {
                        if (caughtEx7 is CancellationException) throw caughtEx7
                        if (caughtEx7 is Error) throw caughtEx7
                        catchLogger.debug("Recovered exception: ${caughtEx7.message ?: caughtEx7}")
                        false
                    }
                }

                override fun sendEnd() {
                    if (closed) return
                    try {
                        val payload: dynamic = js("({})")
                        payload.type = "end"
                        port1.postMessage(payload)
                    } catch (caughtEx8: Throwable) {
                        if (caughtEx8 is CancellationException) throw caughtEx8
                        if (caughtEx8 is Error) throw caughtEx8
                        catchLogger.debug("Recovered exception: ${caughtEx8.message ?: caughtEx8}")
                    }
                }

                override fun sendError(message: String) {
                    if (closed) return
                    try {
                        val payload: dynamic = js("({})")
                        payload.type = "error"
                        payload.message = message
                        port1.postMessage(payload)
                    } catch (caughtEx9: Throwable) {
                        if (caughtEx9 is CancellationException) throw caughtEx9
                        if (caughtEx9 is Error) throw caughtEx9
                        catchLogger.debug("Recovered exception: ${caughtEx9.message ?: caughtEx9}")
                    }
                }

                override fun close() {
                    if (closed) return
                    closed = true
                    WebBrowserDomBridge.clearTimeoutId(timerId)
                    try {
                        val payload: dynamic = js("({})")
                        payload.type = "cancel"
                        port1.postMessage(payload)
                    } catch (caughtEx10: Throwable) {
                        if (caughtEx10 is CancellationException) throw caughtEx10
                        if (caughtEx10 is Error) throw caughtEx10
                        catchLogger.debug("Recovered exception: ${caughtEx10.message ?: caughtEx10}")
                    }
                    try { port1.close() } catch (caughtEx11: Throwable) { if (caughtEx11 is CancellationException) throw caughtEx11; if (caughtEx11 is Error) throw caughtEx11; catchLogger.debug("Recovered exception: ${caughtEx11.message ?: caughtEx11}") }
                }
            }
        } catch (caughtEx12: Throwable) {
            if (caughtEx12 is CancellationException) throw caughtEx12
            if (caughtEx12 is Error) throw caughtEx12
            catchLogger.debug("Recovered exception: ${caughtEx12.message ?: caughtEx12}")
            null
        }
    }

    actual fun installServiceWorkerStreamPluginIfInWorker() {
        if (!WebWorkerGlobalBridge.isWorkerGlobalScope || !WebWorkerGlobalBridge.hasServiceWorkerHost()) return
        js(
            "(function(){ " +
                "if (self.__genericuiMediaStreamPluginInstalled) return; " +
                "self.__genericuiMediaStreamPluginInstalled = true; " +
                "const streams = new Map(); " +
                "self.GenericUiServiceWorker.registerPlugin({ " +
                "  onMessage: function(event) { " +
                "    const d = event && event.data; " +
                "    if (!d || d.type !== '__genericui_stream_open__') return; " +
                "    const port = event.ports && event.ports[0]; " +
                "    if (!port) return; " +
                "    const entry = { url: d.url, mimeType: d.mimeType || 'application/octet-stream', contentLength: d.contentLength || 0, port: port, queue: [], ended: false, err: null, controller: null }; " +
                "    streams.set(d.url, entry); " +
                "    port.onmessage = function(ev) { " +
                "      const m = ev && ev.data; if (!m) return; " +
                "      if (m.type === 'chunk' && m.data) { " +
                "        const u8 = m.data instanceof Uint8Array ? m.data : new Uint8Array(m.data); " +
                "        if (entry.controller) { try { entry.controller.enqueue(u8); } catch (_e) {} } else { entry.queue.push(u8); } " +
                "      } else if (m.type === 'end') { " +
                "        entry.ended = true; " +
                "        if (entry.controller) { try { entry.controller.close(); } catch (_e) {} streams.delete(entry.url); } " +
                "      } else if (m.type === 'error') { " +
                "        entry.err = new Error(m.message || 'Stream error'); " +
                "        if (entry.controller) { try { entry.controller.error(entry.err); } catch (_e) {} streams.delete(entry.url); } " +
                "      } else if (m.type === 'cancel') { " +
                "        streams.delete(entry.url); try { port.close(); } catch (_e) {} " +
                "      } " +
                "    }; " +
                "    port.postMessage({ type: '__genericui_stream_ack__', streamId: d.streamId }); " +
                "  }, " +
                "  onFetch: function(event) { " +
                "    const req = event && event.request; if (!req || req.method !== 'GET') return false; " +
                "    const path = new URL(req.url).pathname; " +
                "    const entry = streams.get(path); if (!entry) return false; " +
                "    const rs = new ReadableStream({ " +
                "      start: function(controller) { " +
                "        entry.controller = controller; " +
                "        while (entry.queue.length > 0) { controller.enqueue(entry.queue.shift()); } " +
                "        if (entry.err) { controller.error(entry.err); streams.delete(path); } " +
                "        else if (entry.ended) { controller.close(); streams.delete(path); } " +
                "      }, " +
                "      pull: function() { try { entry.port.postMessage({ type: 'pull' }); } catch (_e) {} }, " +
                "      cancel: function() { streams.delete(path); try { entry.port.postMessage({ type: 'cancel' }); entry.port.close(); } catch (_e) {} } " +
                "    }); " +
                "    const headers = { 'Content-Type': entry.mimeType }; " +
                "    if (entry.contentLength > 0) headers['Content-Length'] = String(entry.contentLength); " +
                "    event.respondWith(new Response(rs, { status: 200, headers: headers })); " +
                "    return true; " +
                "  } " +
                "}); " +
            "})()"
        )
    }
}
