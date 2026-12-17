package com.nexustools.genericui.ext.pip.web

import kotlinx.coroutines.CancellationException

private var activeDocumentPipWin: dynamic = null
private var activeDocumentPipCloseCallback: (() -> Unit)? = null
private var activeVideoPipElement: dynamic = null
private var activeVideoPipLeaveHandler: dynamic = null

private fun hasDomWindow(): Boolean =
    js("typeof window !== 'undefined' && window !== null && typeof document !== 'undefined' && document !== null") as Boolean

internal actual object WebPipInteropBridge {

    actual fun isBrowserEnvironment(): Boolean = hasDomWindow()

    actual fun isDocumentPipSupported(): Boolean {
        if (!hasDomWindow()) return false
        return js("typeof window.documentPictureInPicture !== 'undefined' && window.documentPictureInPicture !== null && typeof window.documentPictureInPicture.requestWindow === 'function'") as Boolean
    }

    actual fun isVideoElementPipSupported(): Boolean {
        if (!hasDomWindow()) return false
        return js("document.pictureInPictureEnabled === true") as Boolean
    }

    actual fun isDocumentHidden(): Boolean {
        if (!hasDomWindow()) return false
        return js("document.hidden === true || document.visibilityState === 'hidden'") as Boolean
    }

    actual fun observeDocumentVisibility(onHiddenChanged: (Boolean) -> Unit): () -> Unit {
        if (!hasDomWindow()) return {}
        val doc: dynamic = js("document")
        val listener: dynamic = { _: dynamic ->
            onHiddenChanged(isDocumentHidden())
        }
        try {
            doc.addEventListener("visibilitychange", listener)
        } catch (err: Throwable) {
            if (err is CancellationException || err is Error) throw err
        }
        return {
            try {
                doc.removeEventListener("visibilitychange", listener)
            } catch (err: Throwable) {
                if (err is CancellationException || err is Error) throw err
            }
        }
    }

    actual fun openDocumentPipWindow(
        widthPx: Int,
        heightPx: Int,
        title: String,
        rootPeer: Any?,
        onBeforeAttach: () -> Unit,
        onEntered: () -> Unit,
        onClosed: () -> Unit,
        onFailed: () -> Unit
    ): Boolean {
        if (!isDocumentPipSupported() || rootPeer == null) return false
        return try {
            closeDocumentPipWindow()
            val dpip: dynamic = js("window.documentPictureInPicture")
            val opts: dynamic = js("({})")
            opts.width = widthPx.coerceAtLeast(160)
            opts.height = heightPx.coerceAtLeast(90)
            val promise: dynamic = dpip.requestWindow(opts)
            activeDocumentPipCloseCallback = onClosed
            promise.then(
                { pipWin: dynamic ->
                    activeDocumentPipWin = pipWin
                    try {
                        val pipDoc = pipWin.document
                        if (title.isNotBlank()) {
                            pipDoc.title = title
                        }
                        val srcRoot: dynamic = js("document.documentElement")
                        val bsTheme = srcRoot?.getAttribute("data-bs-theme") as? String
                        if (!bsTheme.isNullOrBlank()) {
                            pipDoc.documentElement.setAttribute("data-bs-theme", bsTheme)
                        }
                        pipDoc.documentElement.style.width = "100%"
                        pipDoc.documentElement.style.height = "100%"
                        pipDoc.documentElement.style.margin = "0"
                        pipDoc.documentElement.style.padding = "0"
                        pipDoc.documentElement.style.overflow = "hidden"
                        pipDoc.documentElement.style.background = "#000"

                        pipDoc.body.style.width = "100%"
                        pipDoc.body.style.height = "100%"
                        pipDoc.body.style.margin = "0"
                        pipDoc.body.style.padding = "0"
                        pipDoc.body.style.overflow = "hidden"
                        pipDoc.body.style.background = "#000"

                        val seenHrefs = HashSet<String>()
                        val headNodes: dynamic = js("Array.from(document.querySelectorAll('link[rel~=\"stylesheet\"], style'))")
                        val headLen = (headNodes.length as? Int) ?: 0
                        for (i in 0 until headLen) {
                            val node = headNodes[i] ?: continue
                            val tag = (node.tagName as? String)?.lowercase()
                            if (tag == "link") {
                                val href = node.href as? String
                                if (!href.isNullOrBlank() && seenHrefs.add(href)) {
                                    val link = pipDoc.createElement("link")
                                    link.rel = "stylesheet"
                                    link.href = href
                                    pipDoc.head.appendChild(link)
                                }
                            } else if (tag == "style") {
                                val styleEl = pipDoc.createElement("style")
                                styleEl.textContent = node.textContent ?: ""
                                pipDoc.head.appendChild(styleEl)
                            }
                        }
                        val srcSheets: dynamic = js("Array.from(document.styleSheets)")
                        val len = (srcSheets.length as? Int) ?: 0
                        for (i in 0 until len) {
                            val sheet = srcSheets[i]
                            val href = sheet?.href as? String
                            if (!href.isNullOrBlank() && seenHrefs.add(href)) {
                                val link = pipDoc.createElement("link")
                                link.rel = "stylesheet"
                                link.href = href
                                pipDoc.head.appendChild(link)
                            }
                        }

                        val playingVideos: dynamic = js("Array.from(document.querySelectorAll('video')).filter(function(v) { return !v.paused && !v.ended; })")
                        onBeforeAttach()
                        pipDoc.body.appendChild(rootPeer.asDynamic())
                        val pvLen = (playingVideos.length as? Int) ?: 0
                        for (i in 0 until pvLen) {
                            val v = playingVideos[i]
                            if (v != null && v.isConnected == true && v.paused == true) {
                                try {
                                    val playPromise = v.play()
                                    if (playPromise != null && playPromise.catch != null) {
                                        playPromise.catch { _: dynamic -> }
                                    }
                                } catch (err: Throwable) {
                                    if (err is CancellationException || err is Error) throw err
                                }
                            }
                        }
                        pipWin.addEventListener("pagehide") { _: dynamic ->
                            val cb = activeDocumentPipCloseCallback
                            activeDocumentPipWin = null
                            activeDocumentPipCloseCallback = null
                            cb?.invoke()
                        }
                    } catch (err: Throwable) {
                        if (err is CancellationException || err is Error) throw err
                    }
                    onEntered()
                },
                { _: dynamic ->
                    activeDocumentPipWin = null
                    activeDocumentPipCloseCallback = null
                    onFailed()
                }
            )
            true
        } catch (err: Throwable) {
            if (err is CancellationException || err is Error) throw err
            activeDocumentPipWin = null
            activeDocumentPipCloseCallback = null
            false
        }
    }

    actual fun runWithVideoPlaybackPreserved(rootPeer: Any?, block: () -> Unit) {
        if (!hasDomWindow() || rootPeer == null) {
            block()
            return
        }
        val playingVideos = try {
            val rootDyn = rootPeer.asDynamic()
            if (rootDyn.querySelectorAll != null) {
                rootDyn.querySelectorAll("video")
            } else {
                null
            }
        } catch (err: Throwable) {
            if (err is CancellationException || err is Error) throw err
            null
        }
        val toResume = mutableListOf<dynamic>()
        if (playingVideos != null) {
            val len = (playingVideos.length as? Int) ?: 0
            for (i in 0 until len) {
                val v = playingVideos[i]
                if (v != null && v.paused == false && v.ended == false) {
                    toResume.add(v)
                }
            }
        }
        block()
        for (v in toResume) {
            try {
                if (v.isConnected == true && v.paused == true) {
                    val playPromise = v.play()
                    if (playPromise != null && playPromise.catch != null) {
                        playPromise.catch { _: dynamic -> }
                    }
                }
            } catch (err: Throwable) {
                if (err is CancellationException || err is Error) throw err
            }
        }
    }

    actual fun closeDocumentPipWindow() {
        val pipWin = activeDocumentPipWin
        activeDocumentPipWin = null
        activeDocumentPipCloseCallback = null
        if (pipWin != null) {
            try {
                pipWin.close()
            } catch (err: Throwable) {
                if (err is CancellationException || err is Error) throw err
            }
        }
    }

    actual fun attachInPlaceRoot(rootPeer: Any?): Boolean {
        if (!hasDomWindow() || rootPeer == null) return false
        return try {
            val body: dynamic = js("document.body")
            if (body != null) {
                body.appendChild(rootPeer.asDynamic())
                true
            } else {
                false
            }
        } catch (err: Throwable) {
            if (err is CancellationException || err is Error) throw err
            false
        }
    }

    actual fun detachInPlaceRoot(rootPeer: Any?) {
        if (!hasDomWindow() || rootPeer == null) return
        try {
            val el = rootPeer.asDynamic()
            if (el.parentNode != null) {
                el.parentNode.removeChild(el)
            }
        } catch (err: Throwable) {
            if (err is CancellationException || err is Error) throw err
        }
    }

    actual fun isHtmlVideoElement(peer: Any?): Boolean {
        if (!hasDomWindow() || peer == null) return false
        return try {
            val el = peer.asDynamic()
            val tag = (el.tagName as? String)?.lowercase()
            tag == "video"
        } catch (err: Throwable) {
            if (err is CancellationException || err is Error) throw err
            false
        }
    }

    actual fun requestVideoElementPip(
        videoPeer: Any?,
        onEntered: () -> Unit,
        onExited: () -> Unit,
        onFailed: () -> Unit
    ): Boolean {
        if (!isVideoElementPipSupported() || !isHtmlVideoElement(videoPeer)) return false
        return try {
            val el = videoPeer.asDynamic()
            val leaveListener: dynamic = { _: dynamic ->
                if (activeVideoPipElement === el) {
                    activeVideoPipElement = null
                    activeVideoPipLeaveHandler = null
                    onExited()
                }
            }
            activeVideoPipElement = el
            activeVideoPipLeaveHandler = leaveListener
            el.addEventListener("leavepictureinpicture", leaveListener)
            val promise = el.requestPictureInPicture()
            promise.then(
                { _: dynamic -> onEntered() },
                { _: dynamic ->
                    if (activeVideoPipElement === el) {
                        try {
                            el.removeEventListener("leavepictureinpicture", leaveListener)
                        } catch (err: Throwable) {
                            if (err is CancellationException || err is Error) throw err
                        }
                        activeVideoPipElement = null
                        activeVideoPipLeaveHandler = null
                    }
                    onFailed()
                }
            )
            true
        } catch (err: Throwable) {
            if (err is CancellationException || err is Error) throw err
            activeVideoPipElement = null
            activeVideoPipLeaveHandler = null
            false
        }
    }

    actual fun exitVideoElementPip(): Boolean {
        val el = activeVideoPipElement
        val listener = activeVideoPipLeaveHandler
        activeVideoPipElement = null
        activeVideoPipLeaveHandler = null
        if (el != null && listener != null) {
            try {
                el.removeEventListener("leavepictureinpicture", listener)
            } catch (err: Throwable) {
                if (err is CancellationException || err is Error) throw err
            }
        }
        if (!hasDomWindow()) return false
        return try {
            val hasActive = js("document.pictureInPictureElement !== null && typeof document.exitPictureInPicture === 'function'") as Boolean
            if (hasActive) {
                js("document.exitPictureInPicture()")
                true
            } else {
                false
            }
        } catch (err: Throwable) {
            if (err is CancellationException || err is Error) throw err
            false
        }
    }
}
