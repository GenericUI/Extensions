package com.nexustools.genericui.ext.fontawesome

import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin common rasterizer that converts a [FontAwesomeIconEntry]'s SVG path geometry into
 * an in-memory RGBA [ImageBuffer] for Tier 3 lazy fallback rendering.
 *
 * Supports absolute and relative `M/m`, `L/l`, `H/h`, `V/v`, `Q/q`, `C/c`, and `Z/z` commands
 * with even-odd scanline filling.
 */
object FontAwesomeRasterizer {
    private data class Point(val x: Float, val y: Float)

    /**
     * Rasterizes [entry] into a new [sizePx] x [sizePx] [ImageBuffer] tinted with [colorHex].
     */
    fun rasterize(
        entry: FontAwesomeIconEntry,
        style: FontAwesomeIconStyle,
        sizePx: Int,
        colorHex: String,
        secondaryOpacity: Float = 0.4f
    ): ImageBuffer {
        val safeSize = sizePx.coerceAtLeast(1)
        val buffer = ImageBuffer(safeSize, safeSize, PixelFormat.RGBA_8888)
        val primaryColor = RgbaColor.fromCss(colorHex) ?: RgbaColor(0, 0, 0, 255)
        val scaleX = safeSize.toFloat() / entry.viewBoxWidth.coerceAtLeast(1)
        val scaleY = safeSize.toFloat() / entry.viewBoxHeight.coerceAtLeast(1)
        val scale = min(scaleX, scaleY)
        val offsetX = (safeSize - entry.viewBoxWidth * scale) * 0.5f
        val offsetY = (safeSize - entry.viewBoxHeight * scale) * 0.5f

        val secondary = entry.secondarySvgPath
        if (style == FontAwesomeIconStyle.DUOTONE && !secondary.isNullOrBlank()) {
            val secondaryAlpha = (primaryColor.a * secondaryOpacity.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
            val secondaryColor = primaryColor.copy(a = secondaryAlpha)
            fillPath(buffer, secondary, scale, offsetX, offsetY, secondaryColor)
        }
        fillPath(buffer, entry.svgPath, scale, offsetX, offsetY, primaryColor)
        return buffer
    }

    private fun fillPath(
        buffer: ImageBuffer,
        pathData: String,
        scale: Float,
        offsetX: Float,
        offsetY: Float,
        color: RgbaColor
    ) {
        val polygons = parseSubpaths(pathData)
        if (polygons.isEmpty()) return

        val width = buffer.width
        val height = buffer.height
        val intersections = mutableListOf<Float>()

        for (py in 0 until height) {
            val sampleY = (py + 0.5f - offsetY) / scale
            intersections.clear()

            for (poly in polygons) {
                val count = poly.size
                if (count < 2) continue
                for (i in 0 until count) {
                    val a = poly[i]
                    val b = poly[(i + 1) % count]
                    val dy = b.y - a.y
                    if (dy == 0f) continue
                    val crosses = (a.y <= sampleY && b.y > sampleY) || (b.y <= sampleY && a.y > sampleY)
                    if (crosses) {
                        val t = (sampleY - a.y) / dy
                        intersections.add(a.x + t * (b.x - a.x))
                    }
                }
            }

            if (intersections.size < 2) continue
            intersections.sort()

            var idx = 0
            while (idx + 1 < intersections.size) {
                val xStart = max(0, floor(intersections[idx] * scale + offsetX).toInt())
                val xEnd = min(width - 1, ceil(intersections[idx + 1] * scale + offsetX).toInt())
                for (px in xStart..xEnd) {
                    buffer.setPixel(px, py, blendPixel(buffer.getPixel(px, py), color))
                }
                idx += 2
            }
        }
    }

    private fun blendPixel(dst: RgbaColor, src: RgbaColor): RgbaColor {
        val sa = src.alphaFloat
        if (sa <= 0f) return dst
        if (sa >= 1f || dst.a == 0) return src
        val da = dst.alphaFloat
        val outA = sa + da * (1f - sa)
        val r = ((src.r * sa + dst.r * da * (1f - sa)) / outA).toInt().coerceIn(0, 255)
        val g = ((src.g * sa + dst.g * da * (1f - sa)) / outA).toInt().coerceIn(0, 255)
        val b = ((src.b * sa + dst.b * da * (1f - sa)) / outA).toInt().coerceIn(0, 255)
        val a = (outA * 255f + 0.5f).toInt().coerceIn(0, 255)
        return RgbaColor(r, g, b, a)
    }

    private fun parseSubpaths(pathData: String): List<List<Point>> {
        val tokens = tokenizePath(pathData)
        val polygons = mutableListOf<List<Point>>()
        var current = mutableListOf<Point>()
        var cursorX = 0f
        var cursorY = 0f
        var startX = 0f
        var startY = 0f
        var command = ' '
        var i = 0

        fun isCommand(tok: String): Boolean = tok.length == 1 && tok[0].isLetter()
        fun nextFloat(): Float = tokens[i++].toFloat()

        while (i < tokens.size) {
            if (isCommand(tokens[i])) {
                command = tokens[i++][0]
            }
            when (command) {
                'M', 'm' -> {
                    if (current.size >= 3) polygons.add(current)
                    current = mutableListOf()
                    val x = nextFloat()
                    val y = nextFloat()
                    if (command == 'm') {
                        cursorX += x
                        cursorY += y
                    } else {
                        cursorX = x
                        cursorY = y
                    }
                    startX = cursorX
                    startY = cursorY
                    current.add(Point(cursorX, cursorY))
                    command = if (command == 'm') 'l' else 'L'
                }
                'L', 'l' -> {
                    val x = nextFloat()
                    val y = nextFloat()
                    if (command == 'l') {
                        cursorX += x
                        cursorY += y
                    } else {
                        cursorX = x
                        cursorY = y
                    }
                    current.add(Point(cursorX, cursorY))
                }
                'H', 'h' -> {
                    val x = nextFloat()
                    cursorX = if (command == 'h') cursorX + x else x
                    current.add(Point(cursorX, cursorY))
                }
                'V', 'v' -> {
                    val y = nextFloat()
                    cursorY = if (command == 'v') cursorY + y else y
                    current.add(Point(cursorX, cursorY))
                }
                'Q', 'q' -> {
                    val cx = nextFloat()
                    val cy = nextFloat()
                    val ex = nextFloat()
                    val ey = nextFloat()
                    val acx = if (command == 'q') cursorX + cx else cx
                    val acy = if (command == 'q') cursorY + cy else cy
                    val aex = if (command == 'q') cursorX + ex else ex
                    val aey = if (command == 'q') cursorY + ey else ey
                    val p0x = cursorX
                    val p0y = cursorY
                    for (step in 1..6) {
                        val t = step / 6f
                        val inv = 1f - t
                        val px = inv * inv * p0x + 2f * inv * t * acx + t * t * aex
                        val py = inv * inv * p0y + 2f * inv * t * acy + t * t * aey
                        current.add(Point(px, py))
                    }
                    cursorX = aex
                    cursorY = aey
                }
                'C', 'c' -> {
                    val c1x = nextFloat()
                    val c1y = nextFloat()
                    val c2x = nextFloat()
                    val c2y = nextFloat()
                    val ex = nextFloat()
                    val ey = nextFloat()
                    val ac1x = if (command == 'c') cursorX + c1x else c1x
                    val ac1y = if (command == 'c') cursorY + c1y else c1y
                    val ac2x = if (command == 'c') cursorX + c2x else c2x
                    val ac2y = if (command == 'c') cursorY + c2y else c2y
                    val aex = if (command == 'c') cursorX + ex else ex
                    val aey = if (command == 'c') cursorY + ey else ey
                    val p0x = cursorX
                    val p0y = cursorY
                    for (step in 1..8) {
                        val t = step / 8f
                        val inv = 1f - t
                        val px = inv * inv * inv * p0x +
                            3f * inv * inv * t * ac1x +
                            3f * inv * t * t * ac2x +
                            t * t * t * aex
                        val py = inv * inv * inv * p0y +
                            3f * inv * inv * t * ac1y +
                            3f * inv * t * t * ac2y +
                            t * t * t * aey
                        current.add(Point(px, py))
                    }
                    cursorX = aex
                    cursorY = aey
                }
                'Z', 'z' -> {
                    if (current.size >= 3) {
                        polygons.add(current)
                    }
                    current = mutableListOf()
                    cursorX = startX
                    cursorY = startY
                }
                else -> {
                    i++
                }
            }
        }
        if (current.size >= 3) {
            polygons.add(current)
        }
        return polygons
    }

    private fun tokenizePath(pathData: String): List<String> {
        val tokens = mutableListOf<String>()
        var idx = 0
        val len = pathData.length
        while (idx < len) {
            val ch = pathData[idx]
            when {
                ch.isWhitespace() || ch == ',' -> idx++
                ch.isLetter() -> {
                    tokens.add(ch.toString())
                    idx++
                }
                ch == '-' || ch == '+' || ch.isDigit() || ch == '.' -> {
                    val start = idx
                    if (ch == '-' || ch == '+') idx++
                    var seenDot = false
                    while (idx < len) {
                        val c = pathData[idx]
                        if (c.isDigit()) {
                            idx++
                        } else if (c == '.' && !seenDot) {
                            seenDot = true
                            idx++
                        } else {
                            break
                        }
                    }
                    tokens.add(pathData.substring(start, idx))
                }
                else -> idx++
            }
        }
        return tokens
    }
}
