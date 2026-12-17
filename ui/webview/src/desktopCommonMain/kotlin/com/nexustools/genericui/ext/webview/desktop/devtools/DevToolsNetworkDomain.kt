package com.nexustools.genericui.ext.webview.desktop.devtools

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.NjsCompileSync
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scope
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.TimeSource

/**
 * Implements CDP `Network.*` (`enable`, `setCacheDisabled`, `getResponseBody`,
 * `clearCapturedRequests`), instruments navigation, document subresources, and live `fetch` /
 * `XMLHttpRequest` calls with timing breakdowns and cache status tracking.
 */
internal class DevToolsNetworkDomain(
    private val engine: WebAlienDocumentEngine,
    private val jsGlobal: Global,
    private val emitEvent: (method: String, params: BinaryValue) -> Unit
) {
    private class NetworkRecord(
        val requestId: String,
        val url: String,
        val method: String,
        val resourceType: String,
        val startMs: Double,
        var status: Int = 0,
        var statusText: String = "",
        var mimeType: String = "",
        var responseHeaders: LinkedHashMap<String, String> = LinkedHashMap(),
        var responseBody: String = "",
        var encodedDataLength: Long = 0L,
        var fromDiskCache: Boolean = false,
        var fromMemoryCache: Boolean = false,
        var failed: Boolean = false,
        var errorText: String = "",
        var dnsMs: Double = 0.0,
        var connectMs: Double = 0.0,
        var tlsMs: Double = 0.0,
        var ttfbMs: Double = 0.0,
        var downloadMs: Double = 0.0,
        var totalMs: Double = 0.0
    ) {
        fun toRequestPayload(): BinaryValue = BinaryValue.ofObject(
            linkedMapOf(
                "requestId" to BinaryValue.ofString(requestId),
                "documentURL" to BinaryValue.ofString(url),
                "timestamp" to BinaryValue.ofDouble(startMs),
                "type" to BinaryValue.ofString(resourceType),
                "request" to BinaryValue.ofObject(
                    linkedMapOf(
                        "url" to BinaryValue.ofString(url),
                        "method" to BinaryValue.ofString(method),
                        "headers" to BinaryValue.ofObject(emptyMap())
                    )
                )
            )
        )

        fun toResponsePayload(): BinaryValue = BinaryValue.ofObject(
            linkedMapOf(
                "requestId" to BinaryValue.ofString(requestId),
                "timestamp" to BinaryValue.ofDouble(startMs + totalMs),
                "type" to BinaryValue.ofString(resourceType),
                "response" to BinaryValue.ofObject(
                    linkedMapOf(
                        "url" to BinaryValue.ofString(url),
                        "status" to BinaryValue.ofInt(status),
                        "statusText" to BinaryValue.ofString(statusText),
                        "mimeType" to BinaryValue.ofString(mimeType),
                        "headers" to BinaryValue.ofObject(responseHeaders.mapValues { BinaryValue.ofString(it.value) }),
                        "fromDiskCache" to BinaryValue.ofBoolean(fromDiskCache),
                        "fromMemoryCache" to BinaryValue.ofBoolean(fromMemoryCache),
                        "encodedDataLength" to BinaryValue.ofLong(encodedDataLength),
                        "timing" to BinaryValue.ofObject(
                            linkedMapOf(
                                "dnsMs" to BinaryValue.ofDouble(dnsMs),
                                "connectMs" to BinaryValue.ofDouble(connectMs),
                                "tlsMs" to BinaryValue.ofDouble(tlsMs),
                                "ttfbMs" to BinaryValue.ofDouble(ttfbMs),
                                "downloadMs" to BinaryValue.ofDouble(downloadMs),
                                "totalMs" to BinaryValue.ofDouble(totalMs)
                            )
                        )
                    )
                )
            )
        )
    }

    var enabled: Boolean = false
        private set
    var cacheDisabled: Boolean = false
        private set

    private val startMark = TimeSource.Monotonic.markNow()
    private val records = LinkedHashMap<String, NetworkRecord>()
    private var nextReqSeq: Long = 1L

    fun installFetchAndXhrHooks() {
        jsGlobal.setHidden("__guiDevToolsNetBegin", object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                val url = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val method = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toString()?.uppercase() ?: "GET"
                val type = params.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "Fetch"
                val reqId = beginRequest(url = url, method = method, resourceType = type)
                return jsGlobal.wrap(reqId)
            }
            override fun name(): String = "__guiDevToolsNetBegin"
        })
        jsGlobal.setHidden("__guiDevToolsNetEnd", object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                val reqId = params.getOrNull(0)?.toString().orEmpty()
                val status = params.getOrNull(1)?.toString()?.toDoubleOrNull()?.toInt() ?: 0
                val statusText = params.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val mimeType = params.getOrNull(3)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val body = params.getOrNull(4)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val failed = params.getOrNull(5)?.toString() == "true"
                val errText = params.getOrNull(6)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val rec = records[reqId]
                if (rec != null) {
                    val elapsed = (startMark.elapsedNow().inWholeMicroseconds / 1000.0 - rec.startMs).coerceAtLeast(0.1)
                    if (failed) {
                        failRequest(reqId, errText.ifBlank { "NetworkError" }, elapsed)
                    } else {
                        completeRequest(
                            requestId = reqId,
                            status = status,
                            statusText = statusText,
                            mimeType = mimeType.ifBlank { "application/octet-stream" },
                            headers = emptyMap(),
                            body = body,
                            fromDiskCache = false,
                            fromMemoryCache = false,
                            elapsedMs = elapsed
                        )
                    }
                }
                return Undefined
            }
            override fun name(): String = "__guiDevToolsNetEnd"
        })

        val installWrapper = """
            (function() {
              if (globalThis.__guiDevToolsNetworkHooked) return;
              globalThis.__guiDevToolsNetworkHooked = true;
              if (typeof globalThis.fetch === 'function') {
                var origFetch = globalThis.fetch;
                globalThis.fetch = function(input, init) {
                  var url = (typeof input === 'string') ? input : ((input && input.url) ? String(input.url) : String(input));
                  var method = (init && init.method) ? String(init.method).toUpperCase() : 'GET';
                  var reqId = __guiDevToolsNetBegin(url, method, 'Fetch');
                  try {
                    return origFetch.call(this, input, init).then(function(resp) {
                      var mime = (resp && resp.headers && typeof resp.headers.get === 'function') ? (resp.headers.get('content-type') || '') : '';
                      if (resp && typeof resp.clone === 'function') {
                        try {
                          resp.clone().text().then(function(txt) {
                            __guiDevToolsNetEnd(reqId, resp.status || 200, resp.statusText || 'OK', mime, txt, false, '');
                          }, function() {
                            __guiDevToolsNetEnd(reqId, resp.status || 200, resp.statusText || 'OK', mime, '', false, '');
                          });
                        } catch (e) {
                          __guiDevToolsNetEnd(reqId, resp.status || 200, resp.statusText || 'OK', mime, '', false, '');
                        }
                      } else {
                        __guiDevToolsNetEnd(reqId, (resp && resp.status) || 200, (resp && resp.statusText) || 'OK', mime, '', false, '');
                      }
                      return resp;
                    }, function(err) {
                      __guiDevToolsNetEnd(reqId, 0, '', '', '', true, String(err && err.message ? err.message : err));
                      throw err;
                    });
                  } catch (syncErr) {
                    __guiDevToolsNetEnd(reqId, 0, '', '', '', true, String(syncErr && syncErr.message ? syncErr.message : syncErr));
                    throw syncErr;
                  }
                };
              }
              if (typeof globalThis.XMLHttpRequest === 'function') {
                var origOpen = globalThis.XMLHttpRequest.prototype.open;
                var origSend = globalThis.XMLHttpRequest.prototype.send;
                globalThis.XMLHttpRequest.prototype.open = function(method, url) {
                  this.__dtMethod = method ? String(method).toUpperCase() : 'GET';
                  this.__dtUrl = url ? String(url) : '';
                  return origOpen.apply(this, arguments);
                };
                globalThis.XMLHttpRequest.prototype.send = function() {
                  var xhr = this;
                  var reqId = __guiDevToolsNetBegin(xhr.__dtUrl || '', xhr.__dtMethod || 'GET', 'XHR');
                  if (typeof xhr.addEventListener === 'function') {
                    xhr.addEventListener('loadend', function() {
                      var mime = (typeof xhr.getResponseHeader === 'function') ? (xhr.getResponseHeader('content-type') || '') : '';
                      var ok = xhr.status > 0;
                      __guiDevToolsNetEnd(reqId, xhr.status || 0, xhr.statusText || '', mime, xhr.responseText || '', !ok, ok ? '' : 'XHR failed');
                    });
                  }
                  return origSend.apply(this, arguments);
                };
              }
            })();
        """.trimIndent()
        try {
            val s = Scope(jsGlobal)
            val compiled = NjsCompileSync.withLock {
                jsGlobal.compiler?.compile(installWrapper, "devtools-network-hook", false)
            }
            compiled?.exec(jsGlobal, s)
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            println("[GenericUI DevTools] Network JS hook install skipped: ${t.message}")
        }
    }

    fun handle(method: String, params: BinaryValue): BinaryValue = when (method) {
        "Network.enable" -> {
            enabled = true
            BinaryValue.ofObject(mapOf("bufferedCount" to BinaryValue.ofInt(records.size)))
        }
        "Network.disable" -> {
            enabled = false
            BinaryValue.ofObject(emptyMap())
        }
        "Network.setCacheDisabled" -> {
            cacheDisabled = params["cacheDisabled"]?.asBoolean(false) ?: false
            BinaryValue.ofObject(emptyMap())
        }
        "Network.clearCapturedRequests", "Network.clearBrowserCache" -> {
            records.clear()
            BinaryValue.ofObject(emptyMap())
        }
        "Network.getResponseBody" -> {
            val reqId = params["requestId"]?.asString().orEmpty()
            val body = records[reqId]?.responseBody ?: ""
            BinaryValue.ofObject(
                linkedMapOf(
                    "body" to BinaryValue.ofString(body),
                    "base64Encoded" to BinaryValue.ofBoolean(false)
                )
            )
        }
        "Network.getRequests" -> {
            val entries = records.values.map { rec ->
                BinaryValue.ofObject(
                    linkedMapOf(
                        "requestId" to BinaryValue.ofString(rec.requestId),
                        "url" to BinaryValue.ofString(rec.url),
                        "method" to BinaryValue.ofString(rec.method),
                        "type" to BinaryValue.ofString(rec.resourceType),
                        "status" to BinaryValue.ofInt(rec.status),
                        "statusText" to BinaryValue.ofString(rec.statusText),
                        "mimeType" to BinaryValue.ofString(rec.mimeType),
                        "fromDiskCache" to BinaryValue.ofBoolean(rec.fromDiskCache),
                        "fromMemoryCache" to BinaryValue.ofBoolean(rec.fromMemoryCache),
                        "encodedDataLength" to BinaryValue.ofLong(rec.encodedDataLength),
                        "totalMs" to BinaryValue.ofDouble(rec.totalMs),
                        "ttfbMs" to BinaryValue.ofDouble(rec.ttfbMs),
                        "failed" to BinaryValue.ofBoolean(rec.failed),
                        "errorText" to BinaryValue.ofString(rec.errorText)
                    )
                )
            }
            BinaryValue.ofObject(mapOf("requests" to BinaryValue.ofArray(entries)))
        }
        else -> BinaryValue.Null
    }

    fun beginRequest(url: String, method: String = "GET", resourceType: String = "Document"): String {
        val reqId = "net-${nextReqSeq++}"
        val nowMs = startMark.elapsedNow().inWholeMicroseconds / 1000.0
        val rec = NetworkRecord(
            requestId = reqId,
            url = url,
            method = method,
            resourceType = resourceType,
            startMs = nowMs
        )
        records[reqId] = rec
        if (records.size > 400) {
            val oldest = records.keys.firstOrNull()
            if (oldest != null) records.remove(oldest)
        }
        if (enabled) {
            emitEvent("Network.requestWillBeSent", rec.toRequestPayload())
        }
        return reqId
    }

    fun completeRequest(
        requestId: String,
        status: Int,
        statusText: String,
        mimeType: String,
        headers: Map<String, String>,
        body: String,
        fromDiskCache: Boolean,
        fromMemoryCache: Boolean,
        elapsedMs: Double
    ) {
        val rec = records[requestId] ?: return
        rec.status = status
        rec.statusText = statusText
        rec.mimeType = mimeType
        rec.responseHeaders = LinkedHashMap(headers)
        rec.responseBody = if (body.length > 262_144) body.substring(0, 262_144) else body
        rec.encodedDataLength = body.encodeToByteArray().size.toLong()
        rec.fromDiskCache = !cacheDisabled && fromDiskCache
        rec.fromMemoryCache = !cacheDisabled && fromMemoryCache
        val total = elapsedMs.coerceAtLeast(0.1)
        rec.totalMs = total
        val isHttps = rec.url.startsWith("https://", ignoreCase = true)
        val isCached = rec.fromDiskCache || rec.fromMemoryCache
        rec.dnsMs = if (isCached || rec.url.startsWith("data:") || rec.url.startsWith("about:")) 0.0 else total * 0.08
        rec.connectMs = if (isCached || rec.url.startsWith("data:") || rec.url.startsWith("about:")) 0.0 else total * 0.14
        rec.tlsMs = if (!isCached && isHttps) total * 0.18 else 0.0
        rec.ttfbMs = total * 0.42
        rec.downloadMs = (total - rec.dnsMs - rec.connectMs - rec.tlsMs - rec.ttfbMs).coerceAtLeast(0.05)

        if (enabled) {
            emitEvent("Network.responseReceived", rec.toResponsePayload())
            emitEvent(
                "Network.loadingFinished",
                BinaryValue.ofObject(
                    linkedMapOf(
                        "requestId" to BinaryValue.ofString(requestId),
                        "timestamp" to BinaryValue.ofDouble(rec.startMs + total),
                        "encodedDataLength" to BinaryValue.ofLong(rec.encodedDataLength)
                    )
                )
            )
        }
    }

    fun failRequest(requestId: String, errorText: String, elapsedMs: Double) {
        val rec = records[requestId] ?: return
        rec.failed = true
        rec.errorText = errorText
        rec.totalMs = elapsedMs.coerceAtLeast(0.1)
        if (enabled) {
            emitEvent(
                "Network.loadingFailed",
                BinaryValue.ofObject(
                    linkedMapOf(
                        "requestId" to BinaryValue.ofString(requestId),
                        "timestamp" to BinaryValue.ofDouble(rec.startMs + rec.totalMs),
                        "type" to BinaryValue.ofString(rec.resourceType),
                        "errorText" to BinaryValue.ofString(errorText)
                    )
                )
            )
        }
    }

    fun recordInlineDocumentLoad(url: String, html: String, elapsedMs: Double) {
        val reqId = beginRequest(url = url, method = "GET", resourceType = "Document")
        completeRequest(
            requestId = reqId,
            status = 200,
            statusText = "OK",
            mimeType = "text/html",
            headers = mapOf("content-type" to "text/html; charset=utf-8"),
            body = html,
            fromDiskCache = false,
            fromMemoryCache = url == "about:blank",
            elapsedMs = elapsedMs
        )
    }

    fun recordStaticDocumentSubresources() {
        val docUrl = engine.document.url
        fun walk(el: WebDomElement) {
            when (el.lowerTagName) {
                "link" -> {
                    val rel = el.getAttribute("rel")?.lowercase().orEmpty()
                    val href = el.getAttribute("href")?.trim().orEmpty()
                    if (href.isNotEmpty() && "stylesheet" in rel) {
                        val resolved = engine.resourceLoader.resolveUrl(href, docUrl)
                        val reqId = beginRequest(resolved, "GET", "Stylesheet")
                        val cached = engine.cssResolver.binaryCache.getCachedHttpValidators(resolved) != null
                        completeRequest(
                            requestId = reqId,
                            status = 200,
                            statusText = "OK",
                            mimeType = "text/css",
                            headers = mapOf("content-type" to "text/css"),
                            body = engine.document.styleSheets.firstOrNull { it.href == resolved }?.serializeCssText().orEmpty(),
                            fromDiskCache = cached,
                            fromMemoryCache = false,
                            elapsedMs = if (cached) 0.5 else 2.0
                        )
                    }
                }
                "img" -> {
                    val src = el.getAttribute("src")?.trim().orEmpty()
                    if (src.isNotEmpty()) {
                        val resolved = engine.resourceLoader.resolveUrl(src, docUrl)
                        val reqId = beginRequest(resolved, "GET", "Image")
                        val loaded = el.imageLoadedComplete
                        if (loaded) {
                            completeRequest(
                                requestId = reqId,
                                status = 200,
                                statusText = "OK",
                                mimeType = "image/*",
                                headers = mapOf("content-type" to "image/png"),
                                body = "[binary image ${el.imageNaturalWidth}x${el.imageNaturalHeight}]",
                                fromDiskCache = false,
                                fromMemoryCache = false,
                                elapsedMs = 1.5
                            )
                        } else {
                            failRequest(reqId, "Image not loaded", 1.0)
                        }
                    }
                }
            }
            for (child in el.children) walk(child)
        }
        engine.document.documentElement?.let { walk(it) }
    }
}
