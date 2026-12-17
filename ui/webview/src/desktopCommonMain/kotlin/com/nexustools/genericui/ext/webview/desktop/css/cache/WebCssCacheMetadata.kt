package com.nexustools.genericui.ext.webview.desktop.css.cache

import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledImportRef
import com.nexustools.knode.codecs.ByteOrder
import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer
import kotlin.coroutines.cancellation.CancellationException

/**
 * Sidecar cache metadata persisted alongside a `.guic` compiled stylesheet for HTTP
 * conditional revalidation (`ETag` / `Last-Modified`), `@import` hash checking, and LRU eviction.
 */
data class WebCssCacheMetadata(
    val cacheKey: String,
    val sourceUrl: String,
    val sourceSha256Hex: String,
    val etag: String? = null,
    val lastModified: String? = null,
    val enumSchemaHash: Int = WebCssEnumSchemaHash.enumSchemaHash,
    val imports: List<WebCompiledImportRef> = emptyList(),
    val binarySizeBytes: Long = 0L,
    val lastAccessSeq: Long = 0L
) {
    /**
     * Serializes this metadata record into little-endian binary format protected by trailing CRC32C.
     */
    fun encode(): ByteArray {
        val out = WritableByteBuffer(256, ByteOrder.LITTLE_ENDIAN)
        out.writeByte('G'.code.toByte())
        out.writeByte('U'.code.toByte())
        out.writeByte('I'.code.toByte())
        out.writeByte('M'.code.toByte())
        out.writeInt(FORMAT_VERSION)
        out.writeInt(enumSchemaHash)
        writeStr(out, cacheKey)
        writeStr(out, sourceUrl)
        writeStr(out, sourceSha256Hex)
        writeStrOrNull(out, etag)
        writeStrOrNull(out, lastModified)
        out.writeInt(imports.size)
        for (imp in imports) {
            writeStr(out, imp.resolvedUrl)
            writeStr(out, imp.contentSha256Hex)
            writeStrOrNull(out, imp.etag)
            writeStrOrNull(out, imp.lastModified)
        }
        out.writeLong(binarySizeBytes)
        out.writeLong(lastAccessSeq)
        val pre = out.toByteArray()
        out.writeInt(WebCssEnumSchemaHash.crc32c(pre, 0, pre.size))
        return out.toByteArray()
    }

    companion object {
        private const val FORMAT_VERSION = 1

        /**
         * Decodes [bytes] into [WebCssCacheMetadata], or returns null on corruption/schema mismatch.
         */
        fun decodeOrNull(bytes: ByteArray): WebCssCacheMetadata? {
            if (bytes.size < 20) return null
            if (bytes[0] != 'G'.code.toByte() ||
                bytes[1] != 'U'.code.toByte() ||
                bytes[2] != 'I'.code.toByte() ||
                bytes[3] != 'M'.code.toByte()
            ) {
                return null
            }
            return try {
                val crcStart = bytes.size - 4
                val reader = ReadableByteBuffer(bytes, ByteOrder.LITTLE_ENDIAN)
                reader.position = crcStart
                val expectedCrc = reader.nextInt()
                val actualCrc = WebCssEnumSchemaHash.crc32c(bytes, 0, crcStart)
                if (expectedCrc != actualCrc) return null

                reader.position = 4
                if (reader.nextInt() != FORMAT_VERSION) return null
                val schemaHash = reader.nextInt()
                if (schemaHash != WebCssEnumSchemaHash.enumSchemaHash) return null
                val cacheKey = readStr(reader)
                val sourceUrl = readStr(reader)
                val sourceSha256Hex = readStr(reader)
                val etag = readStrOrNull(reader)
                val lastModified = readStrOrNull(reader)
                val impCount = reader.nextInt()
                if (impCount < 0 || impCount > 4096) return null
                val imports = ArrayList<WebCompiledImportRef>(impCount)
                for (i in 0 until impCount) {
                    imports.add(
                        WebCompiledImportRef(
                            resolvedUrl = readStr(reader),
                            contentSha256Hex = readStr(reader),
                            etag = readStrOrNull(reader),
                            lastModified = readStrOrNull(reader)
                        )
                    )
                }
                val binSize = reader.nextLong()
                val lastAccessSeq = reader.nextLong()
                if (reader.position != crcStart) return null
                WebCssCacheMetadata(
                    cacheKey = cacheKey,
                    sourceUrl = sourceUrl,
                    sourceSha256Hex = sourceSha256Hex,
                    etag = etag,
                    lastModified = lastModified,
                    enumSchemaHash = schemaHash,
                    imports = imports,
                    binarySizeBytes = binSize,
                    lastAccessSeq = lastAccessSeq
                )
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                null
            }
        }

        private fun writeStr(buf: WritableByteBuffer, s: String) {
            val bytes = s.encodeToByteArray()
            buf.writeInt(bytes.size)
            if (bytes.isNotEmpty()) buf.writeBytes(bytes, 0, bytes.size)
        }

        private fun writeStrOrNull(buf: WritableByteBuffer, s: String?) {
            if (s == null) {
                buf.writeInt(-1)
            } else {
                writeStr(buf, s)
            }
        }

        private fun readStr(r: ReadableByteBuffer): String {
            val len = r.nextInt()
            if (len < 0 || len > r.remaining) throw IllegalStateException("Corrupt string length")
            return if (len == 0) "" else r.nextString(len, "utf8")
        }

        private fun readStrOrNull(r: ReadableByteBuffer): String? {
            val len = r.nextInt()
            if (len == -1) return null
            if (len < 0 || len > r.remaining) throw IllegalStateException("Corrupt nullable string length")
            return if (len == 0) "" else r.nextString(len, "utf8")
        }
    }
}
