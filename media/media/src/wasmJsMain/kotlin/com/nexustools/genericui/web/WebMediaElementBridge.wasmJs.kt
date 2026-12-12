@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.nexustools.genericui.web

import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.buffer.KNodeBufferEncoding

@JsFun("(peer, onPlay, onPlaying, onPause, onEnded, onWaiting, onStalled, onCanPlay, onLoadedData, onSeeked, onTimeUpdate, onDurationChange, onLoadedMetadata, onBufferedSync, onProgress, onError) => { " +
    "try { " +
    "  if (peer.__genericUiMediaAttached) return; " +
    "  peer.__genericUiMediaAttached = true; " +
    "  const syncBuffered = (fireProgress) => { " +
    "    try { " +
    "      const b = peer.buffered; " +
    "      if (b && b.length > 0) { " +
    "        const parts = []; " +
    "        let maxEnd = 0; " +
    "        for (let i = 0; i < b.length; i++) { " +
    "          const s = Math.max(0, b.start(i) || 0); " +
    "          const e = Math.max(s, b.end(i) || 0); " +
    "          if (!isNaN(s) && !isNaN(e) && e > s) { " +
    "            parts.push(s + '-' + e); " +
    "            if (e > maxEnd) maxEnd = e; " +
    "          } " +
    "        } " +
    "        if (parts.length > 0) { " +
    "          onBufferedSync(parts.join(','), maxEnd); " +
    "        } " +
    "        if (fireProgress && typeof maxEnd === 'number' && !isNaN(maxEnd) && maxEnd >= 0) { " +
    "          onProgress(maxEnd); " +
    "        } " +
    "      } " +
    "    } catch (err) { " +
    "      onError(err && err.message ? String(err.message) : 'Failed to inspect media buffered ranges'); " +
    "    } " +
    "  }; " +
    "  peer.addEventListener('play', () => { onPlay(); }); " +
    "  peer.addEventListener('playing', () => { onPlaying(); }); " +
    "  peer.addEventListener('pause', () => { onPause(); }); " +
    "  peer.addEventListener('ended', () => { onEnded(); }); " +
    "  peer.addEventListener('waiting', () => { onWaiting(); }); " +
    "  peer.addEventListener('stalled', () => { onStalled(); }); " +
    "  peer.addEventListener('canplay', () => { syncBuffered(false); onCanPlay(); }); " +
    "  peer.addEventListener('loadeddata', () => { syncBuffered(false); onLoadedData(); }); " +
    "  peer.addEventListener('seeked', () => { syncBuffered(false); onSeeked(); }); " +
    "  peer.addEventListener('timeupdate', () => { " +
    "    syncBuffered(false); " +
    "    const ct = typeof peer.currentTime === 'number' && !isNaN(peer.currentTime) ? peer.currentTime : 0; " +
    "    if (ct >= 0) onTimeUpdate(ct); " +
    "  }); " +
    "  const syncDur = () => { " +
    "    const d = typeof peer.duration === 'number' && isFinite(peer.duration) ? peer.duration : 0; " +
    "    if (d > 0) onDurationChange(d); " +
    "  }; " +
    "  peer.addEventListener('durationchange', syncDur); " +
    "  peer.addEventListener('loadedmetadata', () => { syncDur(); syncBuffered(false); onLoadedMetadata(); }); " +
    "  peer.addEventListener('progress', () => { syncBuffered(true); }); " +
    "  peer.addEventListener('error', () => { " +
    "    const errObj = peer.error; " +
    "    const msg = (errObj && errObj.message) ? String(errObj.message) : (errObj && errObj.code ? ('MediaError code ' + errObj.code) : 'Media playback error'); " +
    "    onError(msg); " +
    "  }); " +
    "} catch (e) { " +
    "  onError(e && e.message ? String(e.message) : 'Failed to attach media listeners'); " +
    "} }")
private external fun wasmAttachMediaListeners(
    peer: JsAny,
    onPlay: () -> Unit,
    onPlaying: () -> Unit,
    onPause: () -> Unit,
    onEnded: () -> Unit,
    onWaiting: () -> Unit,
    onStalled: () -> Unit,
    onCanPlay: () -> Unit,
    onLoadedData: () -> Unit,
    onSeeked: () -> Unit,
    onTimeUpdate: (Double) -> Unit,
    onDurationChange: (Double) -> Unit,
    onLoadedMetadata: () -> Unit,
    onBufferedSync: (String, Double) -> Unit,
    onProgress: (Double) -> Unit,
    onError: (String) -> Unit
)

@JsFun("(peer, tagName, mimeType) => { " +
    "try { " +
    "  const tag = (tagName && String(tagName).toLowerCase() === 'audio') ? 'audio' : 'video'; " +
    "  const el = (peer && typeof peer.canPlayType === 'function') ? peer : (typeof document !== 'undefined' ? document.createElement(tag) : null); " +
    "  if (!el || typeof el.canPlayType !== 'function') return false; " +
    "  const res = String(el.canPlayType(mimeType) || '').trim().toLowerCase(); " +
    "  return res === 'probably' || res === 'maybe'; " +
    "} catch (_e) { return false; } }")
private external fun wasmMediaCanPlayType(peer: JsAny?, tagName: String, mimeType: String): Boolean

@JsFun("(peer, seekOffsetSeconds, primeInitialFrame, onError) => { " +
    "try { " +
    "  const preloadAttr = String((typeof peer.getAttribute === 'function' && peer.getAttribute('preload')) || peer.preload || '').trim().toLowerCase(); " +
    "  if (preloadAttr !== 'none') { peer.preload = 'auto'; } " +
    "  if (typeof peer.load === 'function') peer.load(); " +
    "  const isVideo = String(peer.tagName || '').toLowerCase() === 'video'; " +
    "  const applySeek = () => { " +
    "    try { " +
    "      if (seekOffsetSeconds > 0) { peer.currentTime = seekOffsetSeconds; } " +
    "      else if (primeInitialFrame && isVideo && peer.paused !== false && preloadAttr !== 'none') { peer.currentTime = 0.001; } " +
    "    } catch (e) { " +
    "      onError(e && e.message ? String(e.message) : 'Failed to seek during media load'); " +
    "    } " +
    "  }; " +
    "  if ((peer.readyState || 0) >= 1) applySeek(); " +
    "  else { " +
    "    let applied = false; " +
    "    const listener = () => { if (!applied) { applied = true; peer.removeEventListener('loadedmetadata', listener); applySeek(); } }; " +
    "    peer.addEventListener('loadedmetadata', listener); " +
    "  } " +
    "  return true; " +
    "} catch (e) { " +
    "  onError(e && e.message ? String(e.message) : 'Failed to load media source'); " +
    "  return false; " +
    "} }")
private external fun wasmMediaLoad(
    peer: JsAny,
    seekOffsetSeconds: Double,
    primeInitialFrame: Boolean,
    onError: (String) -> Unit
): Boolean

@JsFun("(peer, onRejected) => { " +
    "try { " +
    "  if (typeof peer.play !== 'function') return false; " +
    "  const p = peer.play(); " +
    "  if (p && typeof p.catch === 'function') { " +
    "    p.catch((err) => { " +
    "      const errName = (err && err.name) ? String(err.name) : ''; " +
    "      const msg = (err && err.message) ? String(err.message) : String(err || 'Playback blocked'); " +
    "      const low = msg.toLowerCase(); " +
    "      if (errName === 'AbortError' || low.indexOf('aborterror') !== -1 || low.indexOf('interrupted by a call to pause') !== -1 || low.indexOf('interrupted by a new load request') !== -1) return; " +
    "      onRejected(msg); " +
    "    }); " +
    "  } " +
    "  return true; " +
    "} catch (e) { onRejected((e && e.message) ? String(e.message) : String(e || 'Playback failed')); return false; } }")
private external fun wasmMediaPlay(peer: JsAny, onRejected: (String) -> Unit): Boolean

@JsFun("(peer) => { " +
    "if (typeof peer.pause === 'function') { peer.pause(); return true; } " +
    "return false; }")
private external fun wasmMediaPause(peer: JsAny): Boolean

@JsFun("(peer, seconds, onError) => { " +
    "try { " +
    "  const s = seconds < 0 ? 0 : seconds; " +
    "  if ((peer.readyState || 0) >= 1) { peer.currentTime = s; } " +
    "  else { " +
    "    let applied = false; " +
    "    const listener = () => { if (!applied) { applied = true; peer.removeEventListener('loadedmetadata', listener); try { peer.currentTime = s; } catch (e) { onError(e && e.message ? String(e.message) : 'Failed to apply deferred seek'); } } }; " +
    "    peer.addEventListener('loadedmetadata', listener); " +
    "  } " +
    "  return true; " +
    "} catch (e) { " +
    "  onError(e && e.message ? String(e.message) : 'Failed to seek'); " +
    "  return false; " +
    "} }")
private external fun wasmMediaSeekTo(peer: JsAny, seconds: Double, onError: (String) -> Unit): Boolean

@JsFun("(peer, volume) => { peer.volume = Math.max(0, Math.min(1, volume)); return true; }")
private external fun wasmMediaSetVolume(peer: JsAny, volume: Float): Boolean

@JsFun("(peer, muted) => { peer.muted = !!muted; return true; }")
private external fun wasmMediaSetMuted(peer: JsAny, muted: Boolean): Boolean

@JsFun("(peer, rate) => { peer.playbackRate = Math.max(0.25, Math.min(4, rate)); return true; }")
private external fun wasmMediaSetPlaybackRate(peer: JsAny, rate: Float): Boolean

@JsFun("() => { const ua = (typeof navigator !== 'undefined' && navigator.userAgent) ? navigator.userAgent : ''; return /Safari/i.test(ua) && !/Chrome|Chromium|CriOS|Edg|OPR|Firefox|FxiOS/i.test(ua); }")
private external fun wasmIsSafariBrowser(): Boolean

@JsFun("() => typeof window !== 'undefined' && typeof window.ManagedMediaSource !== 'undefined'")
private external fun wasmHasManagedMediaSource(): Boolean

@JsFun("(mimeType) => { try { if (typeof window !== 'undefined' && typeof window.ManagedMediaSource !== 'undefined' && window.ManagedMediaSource.isTypeSupported(mimeType)) return true; if (typeof window !== 'undefined' && typeof window.MediaSource !== 'undefined' && window.MediaSource.isTypeSupported(mimeType)) return true; return false; } catch (_e) { return false; } }")
private external fun wasmIsMseTypeSupported(mimeType: String): Boolean

@JsFun("(url) => { try { if (typeof URL !== 'undefined' && typeof URL.revokeObjectURL === 'function') URL.revokeObjectURL(url); } catch (_e) {} }")
private external fun wasmRevokeObjectUrl(url: String)

@JsFun("(b64) => { const bin = atob(b64); const u8 = new Uint8Array(bin.length); for (let i = 0; i < bin.length; i++) u8[i] = bin.charCodeAt(i) & 0xFF; return u8; }")
private external fun wasmBase64ToUint8Array(b64: String): JsAny

@JsFun("() => []")
private external fun wasmCreateArray(): JsAny

@JsFun("(arr, item) => { arr.push(item); }")
private external fun wasmArrayPush(arr: JsAny, item: JsAny)

@JsFun("(parts, mimeType) => { try { const blob = new Blob(parts, { type: mimeType || 'application/octet-stream' }); return URL.createObjectURL(blob); } catch (_e) { return ''; } }")
private external fun wasmCreateBlobObjectUrl(parts: JsAny, mimeType: String): String

@JsFun("(peer, mimeType, onSourceOpen, onUpdateEnd, onError) => { " +
    "try { " +
    "  const useManaged = typeof window !== 'undefined' && typeof window.ManagedMediaSource !== 'undefined' && window.ManagedMediaSource.isTypeSupported(mimeType); " +
    "  const ms = useManaged ? new window.ManagedMediaSource() : (typeof window !== 'undefined' && typeof window.MediaSource !== 'undefined' ? new window.MediaSource() : null); " +
    "  if (!ms) return null; " +
    "  if (useManaged && peer) { peer.disableRemotePlayback = true; } " +
    "  const url = URL.createObjectURL(ms); " +
    "  const state = { ms: ms, sb: null, url: url, closed: false }; " +
    "  ms.addEventListener('sourceopen', () => { " +
    "    if (state.closed) return; " +
    "    try { " +
    "      const sb = ms.addSourceBuffer(mimeType); " +
    "      state.sb = sb; " +
    "      sb.addEventListener('updateend', () => { if (!state.closed) onUpdateEnd(); }); " +
    "      sb.addEventListener('error', () => { if (!state.closed) onError('MSE SourceBuffer error'); }); " +
    "      onSourceOpen(); " +
    "    } catch (e) { onError((e && e.message) ? String(e.message) : ('Failed to addSourceBuffer for ' + mimeType)); } " +
    "  }); " +
    "  return state; " +
    "} catch (e) { onError((e && e.message) ? String(e.message) : 'Failed to create MediaSource'); return null; } }")
private external fun wasmOpenMseState(
    peer: JsAny?,
    mimeType: String,
    onSourceOpen: () -> Unit,
    onUpdateEnd: () -> Unit,
    onError: (String) -> Unit
): JsAny?

@JsFun("(state) => state && state.url ? String(state.url) : ''")
private external fun wasmMseGetUrl(state: JsAny): String

@JsFun("(state) => !!(state && state.sb && state.sb.updating)")
private external fun wasmMseIsUpdating(state: JsAny): Boolean

@JsFun("(state, u8, onError) => { try { if (!state || state.closed || !state.sb || state.sb.updating) return false; state.sb.appendBuffer(u8); return true; } catch (e) { onError((e && e.message) ? String(e.message) : 'MSE appendBuffer failed'); return false; } }")
private external fun wasmMseAppend(state: JsAny, u8: JsAny, onError: (String) -> Unit): Boolean

@JsFun("(state) => { try { if (!state || state.closed) return; if (state.ms && state.ms.readyState === 'open' && (!state.sb || !state.sb.updating)) state.ms.endOfStream(); } catch (_e) {} }")
private external fun wasmMseEndOfStream(state: JsAny)

@JsFun("(state) => { if (!state || state.closed) return; state.closed = true; try { if (state.ms && state.ms.readyState === 'open') state.ms.endOfStream(); } catch (_e) {} state.sb = null; try { if (state.url) URL.revokeObjectURL(state.url); } catch (_e) {} }")
private external fun wasmMseClose(state: JsAny)

@JsFun("(streamId, mimeType, contentLength, onAck, onPull, onCancel, onTimeout) => { " +
    "try { " +
    "  const controller = (typeof navigator !== 'undefined' && navigator.serviceWorker) ? navigator.serviceWorker.controller : null; " +
    "  if (!controller) return null; " +
    "  const streamPath = '/__genericui_stream__/' + streamId; " +
    "  const ch = new MessageChannel(); " +
    "  const p1 = ch.port1; const p2 = ch.port2; " +
    "  const st = { port1: p1, url: streamPath, acked: false, closed: false, timer: 0 }; " +
    "  st.timer = setTimeout(() => { if (!st.acked && !st.closed) { st.closed = true; try { p1.close(); } catch (_e) {} onTimeout(); } }, 180); " +
    "  p1.onmessage = (ev) => { " +
    "    if (st.closed) return; " +
    "    const d = ev && ev.data; const t = d && d.type; " +
    "    if (t === '__genericui_stream_ack__') { if (!st.acked) { st.acked = true; clearTimeout(st.timer); onAck(); } } " +
    "    else if (t === 'pull') { onPull(); } " +
    "    else if (t === 'cancel') { onCancel(); } " +
    "  }; " +
    "  const meta = { type: '__genericui_stream_open__', streamId: streamId, url: streamPath, mimeType: mimeType || 'application/octet-stream' }; " +
    "  if (contentLength > 0) meta.contentLength = contentLength; " +
    "  controller.postMessage(meta, [p2]); " +
    "  return st; " +
    "} catch (_e) { return null; } }")
private external fun wasmOpenSwStream(
    streamId: String,
    mimeType: String,
    contentLength: Double,
    onAck: () -> Unit,
    onPull: () -> Unit,
    onCancel: () -> Unit,
    onTimeout: () -> Unit
): JsAny?

@JsFun("(st) => st && st.url ? String(st.url) : ''")
private external fun wasmSwStreamUrl(st: JsAny): String

@JsFun("(st, u8) => { try { if (!st || st.closed) return false; st.port1.postMessage({ type: 'chunk', data: u8 }, [u8.buffer]); return true; } catch (_e) { return false; } }")
private external fun wasmSwSendChunk(st: JsAny, u8: JsAny): Boolean

@JsFun("(st) => { try { if (!st || st.closed) return; st.port1.postMessage({ type: 'end' }); } catch (_e) {} }")
private external fun wasmSwSendEnd(st: JsAny)

@JsFun("(st, msg) => { try { if (!st || st.closed) return; st.port1.postMessage({ type: 'error', message: msg }); } catch (_e) {} }")
private external fun wasmSwSendError(st: JsAny, msg: String)

@JsFun("(st) => { if (!st || st.closed) return; st.closed = true; try { clearTimeout(st.timer); } catch (_e) {} try { st.port1.postMessage({ type: 'cancel' }); } catch (_e) {} try { st.port1.close(); } catch (_e) {} }")
private external fun wasmSwClose(st: JsAny)

@JsFun("() => { " +
    "if (typeof self === 'undefined' || !self.GenericUiServiceWorker || typeof self.GenericUiServiceWorker.registerPlugin !== 'function') return; " +
    "if (self.__genericuiMediaStreamPluginInstalled) return; " +
    "self.__genericuiMediaStreamPluginInstalled = true; " +
    "const streams = new Map(); " +
    "self.GenericUiServiceWorker.registerPlugin({ " +
    "  onMessage: function(event) { " +
    "    const d = event && event.data; if (!d || d.type !== '__genericui_stream_open__') return; " +
    "    const port = event.ports && event.ports[0]; if (!port) return; " +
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
    "}); }")
private external fun wasmInstallSwStreamPlugin()

internal actual object WebMediaElementBridge {

    actual fun attachMediaElementListeners(element: WebDomElement) {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return
        WebBrowserDomBridge.withBrowserPeer(element) { rawPeer ->
            val peer = rawPeer as? JsAny ?: return@withBrowserPeer
            wasmAttachMediaListeners(
                peer = peer,
                onPlay = { WebBrowserDomBridge.dispatchBrowserElementEvent(element, "play", null) },
                onPlaying = { WebBrowserDomBridge.dispatchBrowserElementEvent(element, "playing", null) },
                onPause = { WebBrowserDomBridge.dispatchBrowserElementEvent(element, "pause", null) },
                onEnded = { WebBrowserDomBridge.dispatchBrowserElementEvent(element, "ended", null) },
                onWaiting = { WebBrowserDomBridge.dispatchBrowserElementEvent(element, "waiting", null) },
                onStalled = { WebBrowserDomBridge.dispatchBrowserElementEvent(element, "stalled", null) },
                onCanPlay = { WebBrowserDomBridge.dispatchBrowserElementEvent(element, "canplay", null) },
                onLoadedData = { WebBrowserDomBridge.dispatchBrowserElementEvent(element, "loadeddata", null) },
                onSeeked = { WebBrowserDomBridge.dispatchBrowserElementEvent(element, "seeked", null) },
                onTimeUpdate = { ctSeconds ->
                    element.setAttribute("data-current-time", ctSeconds.toString())
                    WebBrowserDomBridge.dispatchBrowserElementEvent(element, "timeupdate", ctSeconds)
                },
                onDurationChange = { durSeconds ->
                    element.setAttribute("data-duration", durSeconds.toString())
                    WebBrowserDomBridge.dispatchBrowserElementEvent(element, "durationchange", durSeconds)
                },
                onLoadedMetadata = {
                    WebBrowserDomBridge.dispatchBrowserElementEvent(element, "loadedmetadata", null)
                },
                onBufferedSync = { rangesStr, maxEnd ->
                    element.setAttribute("data-buffered-ranges", rangesStr)
                    element.setAttribute("data-buffered-time", maxEnd.toString())
                },
                onProgress = { endSec ->
                    element.setAttribute("data-buffered-time", endSec.toString())
                    WebBrowserDomBridge.dispatchBrowserElementEvent(element, "progress", endSec)
                },
                onError = { errMsg ->
                    WebBrowserDomBridge.dispatchBrowserElementEvent(element, "error", errMsg)
                }
            )
        }
    }

    actual fun mediaCanPlayType(element: WebDomElement, mimeType: String): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return wasmMediaCanPlayType(
            peer = WebBrowserDomBridge.unwrapBrowserElement(element) as? JsAny,
            tagName = element.tagName,
            mimeType = mimeType
        )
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
            val peer = rawPeer as? JsAny ?: return@withBrowserPeer false
            wasmMediaLoad(peer, seekOffsetSeconds, primeInitialFrame) { err ->
                WebBrowserDomBridge.dispatchBrowserElementEvent(element, "error", err)
            }
        }
    }

    actual fun mediaPlay(element: WebDomElement, onRejected: ((String) -> Unit)?): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return WebBrowserDomBridge.withBrowserPeer(element) { rawPeer ->
            val peer = rawPeer as? JsAny ?: return@withBrowserPeer false
            wasmMediaPlay(peer) { err ->
                onRejected?.invoke(err)
            }
        }
    }

    actual fun mediaPause(element: WebDomElement): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return WebBrowserDomBridge.withBrowserPeer(element) { rawPeer ->
            val peer = rawPeer as? JsAny ?: return@withBrowserPeer false
            wasmMediaPause(peer)
        }
    }

    actual fun mediaSeekTo(element: WebDomElement, seconds: Double): Boolean {
        val clamped = seconds.coerceAtLeast(0.0)
        element.setAttribute("data-last-seek-sec", clamped.toString())
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return WebBrowserDomBridge.withBrowserPeer(element) { rawPeer ->
            val peer = rawPeer as? JsAny ?: return@withBrowserPeer false
            wasmMediaSeekTo(peer, clamped) { err ->
                WebBrowserDomBridge.dispatchBrowserElementEvent(element, "error", err)
            }
        }
    }

    actual fun mediaSetVolume(element: WebDomElement, volume: Float): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return WebBrowserDomBridge.withBrowserPeer(element) { rawPeer ->
            val peer = rawPeer as? JsAny ?: return@withBrowserPeer false
            wasmMediaSetVolume(peer, volume)
        }
    }

    actual fun mediaSetMuted(element: WebDomElement, muted: Boolean): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return WebBrowserDomBridge.withBrowserPeer(element) { rawPeer ->
            val peer = rawPeer as? JsAny ?: return@withBrowserPeer false
            wasmMediaSetMuted(peer, muted)
        }
    }

    actual fun mediaSetPlaybackRate(element: WebDomElement, rate: Float): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return WebBrowserDomBridge.withBrowserPeer(element) { rawPeer ->
            val peer = rawPeer as? JsAny ?: return@withBrowserPeer false
            wasmMediaSetPlaybackRate(peer, rate)
        }
    }

    private fun bytesToUint8Array(bytes: ByteArray): JsAny {
        val b64 = KNodeBuffer.wrap(bytes).toString(KNodeBufferEncoding.BASE64)
        return wasmBase64ToUint8Array(b64)
    }

    actual fun isSafariBrowser(): Boolean =
        WebBrowserDomBridge.isBrowserEnvironment && wasmIsSafariBrowser()

    actual fun isManagedMediaSourceAvailable(): Boolean =
        WebBrowserDomBridge.isBrowserEnvironment && wasmHasManagedMediaSource()

    actual fun isMseTypeSupported(mimeType: String): Boolean =
        WebBrowserDomBridge.isBrowserEnvironment && mimeType.isNotBlank() && wasmIsMseTypeSupported(mimeType)

    actual fun revokeObjectUrl(url: String) {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return
        if (!url.startsWith("blob:", ignoreCase = true)) return
        wasmRevokeObjectUrl(url)
    }

    actual fun createBlobObjectUrl(chunks: List<ByteArray>, mimeType: String): String? {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return null
        val arr = wasmCreateArray()
        for (chunk in chunks) {
            if (chunk.isNotEmpty()) {
                wasmArrayPush(arr, bytesToUint8Array(chunk))
            }
        }
        return wasmCreateBlobObjectUrl(arr, mimeType.ifBlank { "application/octet-stream" }).takeIf { it.isNotBlank() }
    }

    actual fun openMediaSourceStream(
        element: WebDomElement,
        mimeType: String,
        onSourceOpen: () -> Unit,
        onUpdateEnd: () -> Unit,
        onError: (String) -> Unit
    ): WebMseStreamHandle? {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return null
        val peer = WebBrowserDomBridge.unwrapBrowserElement(element) as? JsAny
        val state = wasmOpenMseState(peer, mimeType, onSourceOpen, onUpdateEnd, onError) ?: return null
        val url = wasmMseGetUrl(state)
        if (url.isBlank()) {
            wasmMseClose(state)
            return null
        }
        return object : WebMseStreamHandle {
            override val objectUrl: String = url
            override val isUpdating: Boolean
                get() = wasmMseIsUpdating(state)

            override fun appendChunk(bytes: ByteArray): Boolean =
                wasmMseAppend(state, bytesToUint8Array(bytes), onError)

            override fun endOfStream() = wasmMseEndOfStream(state)

            override fun close() = wasmMseClose(state)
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
        val state = wasmOpenSwStream(
            streamId = streamId,
            mimeType = mimeType.ifBlank { "application/octet-stream" },
            contentLength = contentLength?.toDouble() ?: -1.0,
            onAck = onAck,
            onPull = onPull,
            onCancel = onCancel,
            onTimeout = onTimeoutOrFail
        ) ?: return null
        val url = wasmSwStreamUrl(state)
        return object : WebSwStreamHandle {
            override val streamUrl: String = url
            override fun sendChunk(bytes: ByteArray): Boolean = wasmSwSendChunk(state, bytesToUint8Array(bytes))
            override fun sendEnd() = wasmSwSendEnd(state)
            override fun sendError(message: String) = wasmSwSendError(state, message)
            override fun close() = wasmSwClose(state)
        }
    }

    actual fun installServiceWorkerStreamPluginIfInWorker() {
        if (!WebWorkerGlobalBridge.isWorkerGlobalScope || !WebWorkerGlobalBridge.hasServiceWorkerHost()) return
        wasmInstallSwStreamPlugin()
    }
}
