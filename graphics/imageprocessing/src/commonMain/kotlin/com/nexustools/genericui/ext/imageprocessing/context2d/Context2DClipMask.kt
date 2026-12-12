package com.nexustools.genericui.ext.imageprocessing.context2d

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * High-precision antialiased 2D stencil/SDF clip mask supporting nested clip intersections for:
 * 1. Fast axis-aligned rectangular clips (zero allocation),
 * 2. Analytical rounded-rectangle SDF clips (`roundRect(...)` with per-corner radii), and
 * 3. Arbitrary curved / polygonal path clips (`EVENODD` and `NONZERO`) rasterized with 4x4 subpixel
 *    coverage into a compact immutable alpha mask region for O(1) `save()` / `restore()`.
 */
internal class Context2DClipMask private constructor(
    val minX: Int,
    val minY: Int,
    val maxX: Int,
    val maxY: Int,
    private val region: AlphaMaskRegion?
) {
    private class AlphaMaskRegion(
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
        val alpha: ByteArray
    ) {
        fun sample(px: Int, py: Int): Float {
            if (px < x || py < y || px >= x + width || py >= y + height) return 0f
            return (alpha[(py - y) * width + (px - x)].toInt() and 0xFF) / 255f
        }
    }

    val hasNonRectMask: Boolean
        get() = region != null

    fun copy(): Context2DClipMask = Context2DClipMask(minX, minY, maxX, maxY, region)

    fun sampleCoverage(px: Int, py: Int): Float {
        if (px < minX || py < minY || px >= maxX || py >= maxY) return 0f
        val r = region ?: return 1f
        return r.sample(px, py)
    }

    fun intersectWithPath(
        path: ImageBufferPath2D,
        matrix: ImageBufferMatrix2D,
        fillRule: ImageBufferFillRule,
        surfaceWidth: Int,
        surfaceHeight: Int
    ): Context2DClipMask {
        if (surfaceWidth <= 0 || surfaceHeight <= 0) return this
        val rr = path.singleRoundRectSpec
        if (rr != null &&
            abs(matrix.b) <= 1e-5f &&
            abs(matrix.c) <= 1e-5f &&
            matrix.a > 0f &&
            matrix.d > 0f
        ) {
            val rx = rr[0] * matrix.a + matrix.e
            val ry = rr[1] * matrix.d + matrix.f
            val rw = rr[2] * matrix.a
            val rh = rr[3] * matrix.d
            val rScale = min(matrix.a, matrix.d)
            val tl = max(0f, rr[4] * rScale)
            val tr = max(0f, rr[5] * rScale)
            val br = max(0f, rr[6] * rScale)
            val bl = max(0f, rr[7] * rScale)
            if (tl <= 0.01f && tr <= 0.01f && br <= 0.01f && bl <= 0.01f) {
                return intersectAabb(
                    nx0 = floor(rx).toInt(),
                    ny0 = floor(ry).toInt(),
                    nx1 = ceil(rx + rw).toInt(),
                    ny1 = ceil(ry + rh).toInt()
                )
            }
            return intersectRoundedRectSdf(rx, ry, rw, rh, tl, tr, br, bl, surfaceWidth, surfaceHeight)
        }

        val subpaths = path.flattenSubpaths(matrix)
        if (subpaths.isEmpty()) return this

        // Detect exact axis-aligned single rectangle polygon to stay zero-allocation when possible.
        detectAxisAlignedRect(subpaths)?.let { rect ->
            return intersectAabb(
                nx0 = floor(rect[0]).toInt(),
                ny0 = floor(rect[1]).toInt(),
                nx1 = ceil(rect[2]).toInt(),
                ny1 = ceil(rect[3]).toInt()
            )
        }

        var pMinX = Float.POSITIVE_INFINITY
        var pMinY = Float.POSITIVE_INFINITY
        var pMaxX = Float.NEGATIVE_INFINITY
        var pMaxY = Float.NEGATIVE_INFINITY
        for (poly in subpaths) {
            var i = 0
            while (i + 1 < poly.size) {
                val vx = poly[i]
                val vy = poly[i + 1]
                if (vx < pMinX) pMinX = vx
                if (vy < pMinY) pMinY = vy
                if (vx > pMaxX) pMaxX = vx
                if (vy > pMaxY) pMaxY = vy
                i += 2
            }
        }
        val ix0 = max(max(0, minX), floor(pMinX).toInt())
        val iy0 = max(max(0, minY), floor(pMinY).toInt())
        val ix1 = min(min(surfaceWidth, maxX), ceil(pMaxX).toInt())
        val iy1 = min(min(surfaceHeight, maxY), ceil(pMaxY).toInt())
        if (ix1 <= ix0 || iy1 <= iy0) {
            return Context2DClipMask(0, 0, 0, 0, AlphaMaskRegion(0, 0, 0, 0, ByteArray(0)))
        }

        val rw = ix1 - ix0
        val rh = iy1 - iy0
        val mask = ByteArray(rw * rh)
        val subOffsets = floatArrayOf(0.125f, 0.375f, 0.625f, 0.875f)
        val existing = region
        val invSamples = 1f / 16f

        for (py in iy0 until iy1) {
            val rowOff = (py - iy0) * rw
            for (px in ix0 until ix1) {
                val baseCov = existing?.sample(px, py) ?: 1f
                if (baseCov <= 0f) {
                    mask[rowOff + (px - ix0)] = 0
                    continue
                }
                var hits = 0
                for (sy in 0 until 4) {
                    val sampleY = py + subOffsets[sy]
                    for (sx in 0 until 4) {
                        val sampleX = px + subOffsets[sx]
                        if (pointInPolylines(sampleX, sampleY, subpaths, fillRule)) {
                            hits++
                        }
                    }
                }
                val polyCov = hits * invSamples
                val combined = (baseCov * polyCov * 255f).roundToInt().coerceIn(0, 255)
                mask[rowOff + (px - ix0)] = combined.toByte()
            }
        }
        return Context2DClipMask(
            minX = ix0,
            minY = iy0,
            maxX = ix1,
            maxY = iy1,
            region = AlphaMaskRegion(ix0, iy0, rw, rh, mask)
        )
    }

    private fun intersectAabb(nx0: Int, ny0: Int, nx1: Int, ny1: Int): Context2DClipMask {
        val ix0 = max(minX, nx0)
        val iy0 = max(minY, ny0)
        val ix1 = min(maxX, nx1)
        val iy1 = min(maxY, ny1)
        if (ix1 <= ix0 || iy1 <= iy0) {
            return Context2DClipMask(0, 0, 0, 0, region)
        }
        return Context2DClipMask(ix0, iy0, ix1, iy1, region)
    }

    private fun intersectRoundedRectSdf(
        rx: Float,
        ry: Float,
        rw: Float,
        rh: Float,
        tl: Float,
        tr: Float,
        br: Float,
        bl: Float,
        surfaceWidth: Int,
        surfaceHeight: Int
    ): Context2DClipMask {
        if (rw <= 0f || rh <= 0f) {
            return Context2DClipMask(0, 0, 0, 0, AlphaMaskRegion(0, 0, 0, 0, ByteArray(0)))
        }
        val ix0 = max(max(0, minX), floor(rx).toInt())
        val iy0 = max(max(0, minY), floor(ry).toInt())
        val ix1 = min(min(surfaceWidth, maxX), ceil(rx + rw).toInt())
        val iy1 = min(min(surfaceHeight, maxY), ceil(ry + rh).toInt())
        if (ix1 <= ix0 || iy1 <= iy0) {
            return Context2DClipMask(0, 0, 0, 0, AlphaMaskRegion(0, 0, 0, 0, ByteArray(0)))
        }

        val halfW = rw * 0.5f
        val halfH = rh * 0.5f
        val cx = rx + halfW
        val cy = ry + halfH
        val maxR = min(halfW, halfH)
        var rTl = tl.coerceIn(0f, maxR)
        var rTr = tr.coerceIn(0f, maxR)
        var rBr = br.coerceIn(0f, maxR)
        var rBl = bl.coerceIn(0f, maxR)
        val scaleTop = if (rTl + rTr > rw && rTl + rTr > 0f) rw / (rTl + rTr) else 1f
        val scaleBottom = if (rBl + rBr > rw && rBl + rBr > 0f) rw / (rBl + rBr) else 1f
        val scaleLeft = if (rTl + rBl > rh && rTl + rBl > 0f) rh / (rTl + rBl) else 1f
        val scaleRight = if (rTr + rBr > rh && rTr + rBr > 0f) rh / (rTr + rBr) else 1f
        val minScale = min(min(scaleTop, scaleBottom), min(scaleLeft, scaleRight))
        if (minScale < 1f) {
            rTl *= minScale
            rTr *= minScale
            rBr *= minScale
            rBl *= minScale
        }

        val maskW = ix1 - ix0
        val maskH = iy1 - iy0
        val mask = ByteArray(maskW * maskH)
        val existing = region
        val feather = 0.55f

        for (py in iy0 until iy1) {
            val sampleY = py + 0.5f
            val relY = sampleY - cy
            val absRelY = abs(relY)
            val rowOff = (py - iy0) * maskW
            for (px in ix0 until ix1) {
                val baseCov = existing?.sample(px, py) ?: 1f
                if (baseCov <= 0f) {
                    mask[rowOff + (px - ix0)] = 0
                    continue
                }
                val sampleX = px + 0.5f
                val relX = sampleX - cx
                val absRelX = abs(relX)
                val r = if (relX > 0f) {
                    if (relY > 0f) rBr else rTr
                } else {
                    if (relY > 0f) rBl else rTl
                }
                val dx = absRelX - (halfW - r)
                val dy = absRelY - (halfH - r)
                val sdf = if (dx <= 0f || dy <= 0f) {
                    max(dx, dy) - r
                } else {
                    hypot(dx, dy) - r
                }
                val cov = when {
                    sdf <= -feather -> 1f
                    sdf >= feather -> 0f
                    else -> ((feather - sdf) / (2f * feather)).coerceIn(0f, 1f)
                }
                val combined = (baseCov * cov * 255f).roundToInt().coerceIn(0, 255)
                mask[rowOff + (px - ix0)] = combined.toByte()
            }
        }
        return Context2DClipMask(
            minX = ix0,
            minY = iy0,
            maxX = ix1,
            maxY = iy1,
            region = AlphaMaskRegion(ix0, iy0, maskW, maskH, mask)
        )
    }

    private fun detectAxisAlignedRect(subpaths: List<FloatArray>): FloatArray? {
        if (subpaths.size != 1) return null
        val poly = subpaths[0]
        val vertexCount = poly.size / 2
        // Closed rect has 4 or 5 vertices (closing point equal to start)
        if (vertexCount != 4 && vertexCount != 5) return null
        if (vertexCount == 5) {
            if (abs(poly[0] - poly[8]) > 1e-3f || abs(poly[1] - poly[9]) > 1e-3f) return null
        }
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until 4) {
            val x = poly[i * 2]
            val y = poly[i * 2 + 1]
            val nx = poly[((i + 1) % 4) * 2]
            val ny = poly[((i + 1) % 4) * 2 + 1]
            val isH = abs(y - ny) <= 1e-3f
            val isV = abs(x - nx) <= 1e-3f
            if (!isH && !isV) return null
            if (x < minX) minX = x
            if (y < minY) minY = y
            if (x > maxX) maxX = x
            if (y > maxY) maxY = y
        }
        return floatArrayOf(minX, minY, maxX, maxY)
    }

    private fun pointInPolylines(
        px: Float,
        py: Float,
        subpaths: List<FloatArray>,
        fillRule: ImageBufferFillRule
    ): Boolean {
        var winding = 0
        var crossings = 0
        for (poly in subpaths) {
            val n = poly.size / 2
            if (n < 3) continue
            for (i in 0 until n) {
                val j = if (i + 1 < n) i + 1 else 0
                val x0 = poly[i * 2]
                val y0 = poly[i * 2 + 1]
                val x1 = poly[j * 2]
                val y1 = poly[j * 2 + 1]
                if ((y0 <= py && y1 > py) || (y1 <= py && y0 > py)) {
                    val t = (py - y0) / (y1 - y0)
                    val ix = x0 + t * (x1 - x0)
                    if (px < ix) {
                        crossings++
                        winding += if (y1 > y0) 1 else -1
                    }
                }
            }
        }
        return when (fillRule) {
            ImageBufferFillRule.EVENODD -> (crossings and 1) != 0
            ImageBufferFillRule.NONZERO -> winding != 0
        }
    }

    companion object {
        fun unrestricted(): Context2DClipMask =
            Context2DClipMask(0, 0, Int.MAX_VALUE, Int.MAX_VALUE, null)
    }
}
