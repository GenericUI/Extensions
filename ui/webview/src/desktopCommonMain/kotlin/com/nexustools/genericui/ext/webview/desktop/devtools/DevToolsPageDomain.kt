package com.nexustools.genericui.ext.webview.desktop.devtools

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.knode.codecs.BinaryValue

/**
 * Implements CDP `Page.*` commands (`enable`, `reload`, `navigate`, `captureScreenshot`,
 * `getResourceTree`), including a pure-Kotlin PNG encoder over the worker's rendered RGBA buffer.
 */
internal class DevToolsPageDomain(
    private val engine: WebAlienDocumentEngine,
    private val onNavigate: (url: String) -> Unit,
    private val onReload: () -> Unit
) {
    var enabled: Boolean = false
        private set

    fun handle(method: String, params: BinaryValue): BinaryValue = when (method) {
        "Page.enable" -> {
            enabled = true
            BinaryValue.ofObject(emptyMap())
        }
        "Page.disable" -> {
            enabled = false
            BinaryValue.ofObject(emptyMap())
        }
        "Page.reload" -> {
            onReload()
            BinaryValue.ofObject(emptyMap())
        }
        "Page.navigate" -> {
            val url = params["url"]?.asString().orEmpty()
            if (url.isNotEmpty()) {
                onNavigate(url)
            }
            BinaryValue.ofObject(
                linkedMapOf(
                    "frameId" to BinaryValue.ofString("main-frame"),
                    "url" to BinaryValue.ofString(engine.document.url)
                )
            )
        }
        "Page.captureScreenshot" -> captureScreenshot()
        "Page.getResourceTree" -> getResourceTree()
        else -> BinaryValue.Null
    }

    private fun captureScreenshot(): BinaryValue {
        engine.ensureLayoutSynced()
        engine.renderAndConsumeDirtyTiles(fullFrame = true)
        val buffer = engine.session.offscreenBuffer.asRgba8888()
        val pngBytes = ImageLoader.encode(buffer, ImageEncodeOptions(format = ImageFormat.PNG))
        val b64 = encodeBase64(pngBytes)
        return BinaryValue.ofObject(mapOf("data" to BinaryValue.ofString(b64)))
    }

    private fun getResourceTree(): BinaryValue {
        val docUrl = engine.document.url
        val resources = ArrayList<BinaryValue>()
        fun walk(el: WebDomElement) {
            when (el.lowerTagName) {
                "script" -> el.getAttribute("src")?.trim()?.takeIf { it.isNotEmpty() }?.let { src ->
                    resources.add(resourceEntry(engine.resourceLoader.resolveUrl(src, docUrl), "Script", "application/javascript"))
                }
                "link" -> {
                    val rel = el.getAttribute("rel")?.lowercase().orEmpty()
                    val href = el.getAttribute("href")?.trim().orEmpty()
                    if (href.isNotEmpty() && ("stylesheet" in rel || "icon" in rel)) {
                        val type = if ("stylesheet" in rel) "Stylesheet" else "Image"
                        val mime = if ("stylesheet" in rel) "text/css" else "image/png"
                        resources.add(resourceEntry(engine.resourceLoader.resolveUrl(href, docUrl), type, mime))
                    }
                }
                "img" -> el.getAttribute("src")?.trim()?.takeIf { it.isNotEmpty() }?.let { src ->
                    resources.add(resourceEntry(engine.resourceLoader.resolveUrl(src, docUrl), "Image", "image/*"))
                }
            }
            for (child in el.children) walk(child)
        }
        engine.document.documentElement?.let { walk(it) }

        return BinaryValue.ofObject(
            mapOf(
                "frameTree" to BinaryValue.ofObject(
                    linkedMapOf(
                        "frame" to BinaryValue.ofObject(
                            linkedMapOf(
                                "id" to BinaryValue.ofString("main-frame"),
                                "url" to BinaryValue.ofString(docUrl),
                                "mimeType" to BinaryValue.ofString("text/html")
                            )
                        ),
                        "resources" to BinaryValue.ofArray(resources)
                    )
                )
            )
        )
    }

    private fun resourceEntry(url: String, type: String, mimeType: String): BinaryValue =
        BinaryValue.ofObject(
            linkedMapOf(
                "url" to BinaryValue.ofString(url),
                "type" to BinaryValue.ofString(type),
                "mimeType" to BinaryValue.ofString(mimeType)
            )
        )

    private fun encodeStoredPng(width: Int, height: Int, rgba: ByteArray): ByteArray {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val stride = w * 4 + 1
        val raw = ByteArray(stride * h)
        for (y in 0 until h) {
            val dstRow = y * stride
            raw[dstRow] = 0 // PNG filter type None
            val srcRow = y * w * 4
            val copyLen = minOf(w * 4, (rgba.size - srcRow).coerceAtLeast(0))
            if (copyLen > 0) {
                rgba.copyInto(raw, destinationOffset = dstRow + 1, startIndex = srcRow, endIndex = srcRow + copyLen)
            }
        }
        val zlib = wrapStoredZlib(raw)
        val out = ArrayList<Byte>(64 + zlib.size)
        // PNG signature
        out.addAll(listOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val ihdr = ByteArray(13)
        writeIntBe(ihdr, 0, w)
        writeIntBe(ihdr, 4, h)
        ihdr[8] = 8 // bit depth
        ihdr[9] = 6 // color type RGBA
        ihdr[10] = 0
        ihdr[11] = 0
        ihdr[12] = 0
        appendPngChunk(out, "IHDR", ihdr)
        appendPngChunk(out, "IDAT", zlib)
        appendPngChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun wrapStoredZlib(raw: ByteArray): ByteArray {
        val maxBlock = 65535
        val blockCount = ((raw.size + maxBlock - 1) / maxBlock).coerceAtLeast(1)
        val out = ByteArray(2 + raw.size + blockCount * 5 + 4)
        out[0] = 0x78
        out[1] = 0x01
        var pos = 2
        var offset = 0
        while (offset < raw.size || pos == 2) {
            val remaining = raw.size - offset
            val len = minOf(remaining, maxBlock)
            val isFinal = (offset + len) >= raw.size
            out[pos++] = if (isFinal) 0x01 else 0x00
            out[pos++] = (len and 0xFF).toByte()
            out[pos++] = ((len ushr 8) and 0xFF).toByte()
            val nlen = len xor 0xFFFF
            out[pos++] = (nlen and 0xFF).toByte()
            out[pos++] = ((nlen ushr 8) and 0xFF).toByte()
            if (len > 0) {
                raw.copyInto(out, destinationOffset = pos, startIndex = offset, endIndex = offset + len)
                pos += len
                offset += len
            }
            if (isFinal) break
        }
        val adler = adler32(raw)
        writeIntBe(out, pos, adler)
        return out
    }

    private fun appendPngChunk(out: MutableList<Byte>, type: String, data: ByteArray) {
        val header = ByteArray(4)
        writeIntBe(header, 0, data.size)
        for (b in header) out.add(b)
        val typeBytes = type.encodeToByteArray()
        for (b in typeBytes) out.add(b)
        for (b in data) out.add(b)
        val crc = crc32(typeBytes, data)
        val crcBytes = ByteArray(4)
        writeIntBe(crcBytes, 0, crc)
        for (b in crcBytes) out.add(b)
    }

    private fun writeIntBe(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }

    private fun adler32(data: ByteArray): Int {
        var a = 1
        var b = 0
        for (byte in data) {
            a = (a + (byte.toInt() and 0xFF)) % 65521
            b = (b + a) % 65521
        }
        return (b shl 16) or a
    }

    private fun crc32(typeBytes: ByteArray, data: ByteArray): Int {
        var crc = -1
        fun update(b: Byte) {
            var c = crc xor (b.toInt() and 0xFF)
            for (k in 0 until 8) {
                c = if ((c and 1) != 0) (c ushr 1) xor -0x12477ce0 else (c ushr 1)
            }
            crc = c
        }
        for (b in typeBytes) update(b)
        for (b in data) update(b)
        return crc xor -1
    }

    private fun encodeBase64(bytes: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder((bytes.size + 2) / 3 * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val has1 = i + 1 < bytes.size
            val has2 = i + 2 < bytes.size
            val b1 = if (has1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (has2) bytes[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(alphabet[(triple ushr 18) and 0x3F])
            sb.append(alphabet[(triple ushr 12) and 0x3F])
            sb.append(if (has1) alphabet[(triple ushr 6) and 0x3F] else '=')
            sb.append(if (has2) alphabet[triple and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }
}
