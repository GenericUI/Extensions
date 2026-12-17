package com.nexustools.genericui.ext.webview.desktop.ipc

import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Thread-safe RGBA8888 host framebuffer receiving dirty rectangle tile updates from the isolated
 * worker OS process via BinaryJson `BinaryValue.ofBytes` packets.
 */
class WebViewHostFramebuffer(
    initialWidth: Int = 1024,
    initialHeight: Int = 768,
    initialDarkTheme: Boolean = false
) {
    private class PreparedTile(
        val tx: Int,
        val ty: Int,
        val tw: Int,
        val th: Int,
        val rgba: ByteArray,
        val bgra: ByteArray
    )

    private val lock = KNodePlatformLock()
    private var bufferWidth: Int = initialWidth.coerceAtLeast(1)
    private var bufferHeight: Int = initialHeight.coerceAtLeast(1)
    private var darkThemeState: Boolean = initialDarkTheme
    private var hasReceivedAnyTile: Boolean = false
    private var rgbaData: ByteArray = createBlankRgba(bufferWidth, bufferHeight, darkThemeState)
    private var bgraData: ByteArray = createBlankBgra(bufferWidth, bufferHeight, darkThemeState)
    private var sequenceCounter: Long = 0L

    val width: Int
        get() = lock.withLock { bufferWidth }

    val height: Int
        get() = lock.withLock { bufferHeight }

    val frameSequence: Long
        get() = lock.withLock { sequenceCounter }

    fun setDarkTheme(dark: Boolean) {
        lock.withLock {
            if (darkThemeState == dark) return
            darkThemeState = dark
            if (!hasReceivedAnyTile) {
                rgbaData = createBlankRgba(bufferWidth, bufferHeight, darkThemeState)
                bgraData = createBlankBgra(bufferWidth, bufferHeight, darkThemeState)
            }
        }
    }

    fun resize(newWidth: Int, newHeight: Int) {
        val w = newWidth.coerceAtLeast(1)
        val h = newHeight.coerceAtLeast(1)
        val (curW, curH, isDark) = lock.withLock { Triple(bufferWidth, bufferHeight, darkThemeState) }
        if (curW == w && curH == h) return
        val nextRgba = createBlankRgba(w, h, isDark)
        val nextBgra = createBlankBgra(w, h, isDark)
        lock.withLock {
            if (bufferWidth == w && bufferHeight == h) return@withLock
            val copyW = minOf(bufferWidth, w)
            val copyH = minOf(bufferHeight, h)
            val copyRowBytes = copyW * 4
            for (y in 0 until copyH) {
                val srcOff = y * bufferWidth * 4
                val dstOff = y * w * 4
                rgbaData.copyInto(nextRgba, dstOff, srcOff, srcOff + copyRowBytes)
                bgraData.copyInto(nextBgra, dstOff, srcOff, srcOff + copyRowBytes)
            }
            bufferWidth = w
            bufferHeight = h
            rgbaData = nextRgba
            bgraData = nextBgra
            sequenceCounter += 1L
        }
    }

    fun applyDirtyTiles(
        frameWidth: Int,
        frameHeight: Int,
        frameSeq: Long,
        tiles: List<BinaryValue>
    ) {
        val fw = frameWidth.coerceAtLeast(1)
        val fh = frameHeight.coerceAtLeast(1)
        // Decode and convert RGBA->BGRA outside the framebuffer lock so paint/IPC threads never stall on pixel math.
        val prepared = ArrayList<PreparedTile>(tiles.size)
        for (tile in tiles) {
            val tx = tile["x"]?.asInt(0) ?: 0
            val ty = tile["y"]?.asInt(0) ?: 0
            val tw = tile["w"]?.asInt(0) ?: 0
            val th = tile["h"]?.asInt(0) ?: 0
            val bytes = tile["rgba"]?.bytesOrNull() ?: continue
            if (tw <= 0 || th <= 0 || bytes.size < tw * th * 4) continue
            val pixelBytes = tw * th * 4
            val bgra = ByteArray(pixelBytes)
            var idx = 0
            while (idx < pixelBytes) {
                bgra[idx] = bytes[idx + 2]
                bgra[idx + 1] = bytes[idx + 1]
                bgra[idx + 2] = bytes[idx]
                bgra[idx + 3] = 0xFF.toByte()
                idx += 4
            }
            prepared.add(PreparedTile(tx, ty, tw, th, bytes, bgra))
        }

        val (currentW, currentH, isDark) = lock.withLock { Triple(bufferWidth, bufferHeight, darkThemeState) }
        val preallocRgba: ByteArray?
        val preallocBgra: ByteArray?
        if (currentW != fw || currentH != fh) {
            preallocRgba = createBlankRgba(fw, fh, isDark)
            preallocBgra = createBlankBgra(fw, fh, isDark)
        } else {
            preallocRgba = null
            preallocBgra = null
        }

        lock.withLock {
            val sizeChanged = bufferWidth != fw || bufferHeight != fh
            if (sizeChanged) {
                bufferWidth = fw
                bufferHeight = fh
                rgbaData = preallocRgba ?: createBlankRgba(fw, fh, darkThemeState)
                bgraData = preallocBgra ?: createBlankBgra(fw, fh, darkThemeState)
            }
            var wroteAnyTile = false
            for (tile in prepared) {
                val startX = tile.tx.coerceIn(0, fw)
                val endX = (tile.tx + tile.tw).coerceIn(startX, fw)
                val startY = tile.ty.coerceIn(0, fh)
                val endY = (tile.ty + tile.th).coerceIn(startY, fh)
                val rowCopyBytes = (endX - startX) * 4
                if (rowCopyBytes <= 0) continue
                wroteAnyTile = true
                val srcSkipX = (startX - tile.tx) * 4
                for (y in startY until endY) {
                    val srcOffset = (y - tile.ty) * tile.tw * 4 + srcSkipX
                    val dstOffset = (y * fw + startX) * 4
                    tile.rgba.copyInto(rgbaData, dstOffset, srcOffset, srcOffset + rowCopyBytes)
                    tile.bgra.copyInto(bgraData, dstOffset, srcOffset, srcOffset + rowCopyBytes)
                }
            }
            if (wroteAnyTile) {
                hasReceivedAnyTile = true
            }
            if (sizeChanged || wroteAnyTile || tiles.isNotEmpty()) {
                sequenceCounter = if (frameSeq > sequenceCounter) frameSeq else sequenceCounter + 1L
            }
        }
    }

    fun copyRgbaSnapshot(): ByteArray = lock.withLock { rgbaData.copyOf() }

    fun copySize(): Pair<Int, Int> = lock.withLock { bufferWidth to bufferHeight }

    fun copyBgraInto(dst: ByteArray): Int = lock.withLock {
        val count = minOf(dst.size, bgraData.size)
        if (count > 0) {
            bgraData.copyInto(dst, 0, 0, count)
        }
        count
    }

    fun copyBgraSnapshot(): ByteArray = lock.withLock { bgraData.copyOf() }

    private fun createBlankRgba(w: Int, h: Int, dark: Boolean): ByteArray {
        val total = w * h * 4
        if (!dark) return ByteArray(total) { (-1).toByte() }
        // Dark surface #1C1C1E (28, 28, 30, 255) eliminates dark-mode white flashes behind glass chrome.
        val out = ByteArray(total)
        var i = 0
        while (i < total) {
            out[i] = 0x1C.toByte()
            out[i + 1] = 0x1C.toByte()
            out[i + 2] = 0x1E.toByte()
            out[i + 3] = 0xFF.toByte()
            i += 4
        }
        return out
    }

    private fun createBlankBgra(w: Int, h: Int, dark: Boolean): ByteArray {
        val total = w * h * 4
        if (!dark) return ByteArray(total) { (-1).toByte() }
        val out = ByteArray(total)
        var i = 0
        while (i < total) {
            out[i] = 0x1E.toByte()
            out[i + 1] = 0x1C.toByte()
            out[i + 2] = 0x1C.toByte()
            out[i + 3] = 0xFF.toByte()
            i += 4
        }
        return out
    }
}
