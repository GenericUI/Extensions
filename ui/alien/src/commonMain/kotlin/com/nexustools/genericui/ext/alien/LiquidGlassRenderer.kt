package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.style.color.RgbaColor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Deterministic CPU pixel renderer for Apple Liquid Glass simulation on `:extensions:ui:alien`
 * offscreen [ImageBuffer] surfaces.
 *
 * Applies:
 * 1. Two-pass separable frosted backdrop blur (`blurRadiusPx`)
 * 2. Vibrancy saturation boost (`saturationBoost`)
 * 3. Optical perimeter refraction (`refractionStrength`)
 * 4. Adaptive light/dark glass tint compositing (`tintOpacity`, `tintColorLight` / `tintColorDark`)
 * 5. Anti-aliased diagonal specular highlight rim (`specularRimOpacity`, `specularRimWidthPx`)
 * 6. Optional platform chrome overlay (`showDeviceFrame`) for iOS, iPadOS, and macOS previews
 */
object LiquidGlassRenderer {

    /**
     * Returns a new [ImageBuffer] copy of [source] with the Liquid Glass simulation effect applied,
     * leaving [source] unmodified.
     */
    fun renderPreview(
        source: ImageBuffer,
        config: LiquidGlassConfig,
        isDark: Boolean,
        region: Rect? = null
    ): ImageBuffer {
        val copy = source.copy()
        apply(copy, config, isDark, region)
        return copy
    }

    /**
     * Applies the Liquid Glass simulation effect directly to [buffer] within [region]
     * (or the entire buffer when [region] is `null`).
     */
    fun apply(
        buffer: ImageBuffer,
        config: LiquidGlassConfig,
        isDark: Boolean,
        region: Rect? = null
    ) {
        if (!config.enabled) return
        val bufW = buffer.width
        val bufH = buffer.height
        if (bufW <= 0 || bufH <= 0) return

        val x0 = (region?.x ?: 0).coerceIn(0, bufW)
        val y0 = (region?.y ?: 0).coerceIn(0, bufH)
        val x1 = (region?.right ?: bufW).coerceIn(0, bufW)
        val y1 = (region?.bottom ?: bufH).coerceIn(0, bufH)
        val rw = x1 - x0
        val rh = y1 - y0
        if (rw <= 0 || rh <= 0) return

        val count = rw * rh
        val srcR = IntArray(count)
        val srcG = IntArray(count)
        val srcB = IntArray(count)
        val srcA = IntArray(count)

        for (ry in 0 until rh) {
            val by = y0 + ry
            val rowOff = ry * rw
            for (rx in 0 until rw) {
                val p = buffer.getPixel(x0 + rx, by)
                val idx = rowOff + rx
                srcR[idx] = p.r
                srcG[idx] = p.g
                srcB[idx] = p.b
                srcA[idx] = p.a
            }
        }

        // 1. Two-pass separable box blur for smooth frosted glass backdrop
        val radius = config.blurRadiusPx.coerceAtMost(max(rw, rh))
        val blurR = srcR.copyOf()
        val blurG = srcG.copyOf()
        val blurB = srcB.copyOf()
        val blurA = srcA.copyOf()
        if (radius > 0) {
            val tmpR = IntArray(count)
            val tmpG = IntArray(count)
            val tmpB = IntArray(count)
            val tmpA = IntArray(count)
            val passes = if (radius >= 4) 2 else 1
            for (pass in 0 until passes) {
                boxBlurHorizontal(blurR, tmpR, rw, rh, radius)
                boxBlurHorizontal(blurG, tmpG, rw, rh, radius)
                boxBlurHorizontal(blurB, tmpB, rw, rh, radius)
                boxBlurHorizontal(blurA, tmpA, rw, rh, radius)
                boxBlurVertical(tmpR, blurR, rw, rh, radius)
                boxBlurVertical(tmpG, blurG, rw, rh, radius)
                boxBlurVertical(tmpB, blurB, rw, rh, radius)
                boxBlurVertical(tmpA, blurA, rw, rh, radius)
            }
        }

        val effectiveRadius = config.cornerRadiusPx.coerceAtMost(min(rw, rh) * 0.5f)
        val tint = config.resolveGlassTint(isDark)
        val tintAlpha = config.tintOpacity.coerceIn(0f, 1f)
        val invTintAlpha = 1f - tintAlpha
        val rimWidth = config.specularRimWidthPx
        val rimOpacity = config.specularRimOpacity.coerceIn(0f, 1f)
        val refractMaxPx = config.refractionStrength * 8f
        val satBoost = config.saturationBoost

        val centerX = rw * 0.5f
        val centerY = rh * 0.5f
        val invDiag = 1f / max(1f, sqrt((rw * rw + rh * rh).toFloat()))
        val rimZone = max(1f, effectiveRadius * 0.75f + 6f)

        // 2-5. Refraction sampling, saturation boost, adaptive glass tint, specular highlight rim
        for (ry in 0 until rh) {
            val py = ry + 0.5f
            val rowOff = ry * rw
            for (rx in 0 until rw) {
                val px = rx + 0.5f
                val sdf = roundedRectSdf(px, py, rw.toFloat(), rh.toFloat(), effectiveRadius)
                if (sdf > 0.5f) {
                    if (config.showDeviceFrame) {
                        buffer.setPixel(x0 + rx, y0 + ry, RgbaColor.TRANSPARENT)
                    }
                    continue
                }

                // Sample coordinate with subtle edge refraction pulled inward toward center
                var sampleX = rx
                var sampleY = ry
                if (refractMaxPx > 0f && sdf > -rimZone) {
                    val edgeFactor = ((sdf + rimZone) / rimZone).coerceIn(0f, 1f)
                    val strength = edgeFactor * edgeFactor * refractMaxPx
                    val dx = centerX - px
                    val dy = centerY - py
                    val len = sqrt(dx * dx + dy * dy)
                    if (len > 0.001f) {
                        sampleX = (rx + (dx / len) * strength).toInt().coerceIn(0, rw - 1)
                        sampleY = (ry + (dy / len) * strength).toInt().coerceIn(0, rh - 1)
                    }
                }

                val sIdx = sampleY * rw + sampleX
                var r = blurR[sIdx].toFloat()
                var g = blurG[sIdx].toFloat()
                var b = blurB[sIdx].toFloat()
                val a = blurA[sIdx]

                // Vibrancy saturation boost
                if (abs(satBoost - 1f) > 0.001f) {
                    val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
                    r = (lum + (r - lum) * satBoost).coerceIn(0f, 255f)
                    g = (lum + (g - lum) * satBoost).coerceIn(0f, 255f)
                    b = (lum + (b - lum) * satBoost).coerceIn(0f, 255f)
                }

                // Adaptive light/dark glass tint
                r = r * invTintAlpha + tint.r * tintAlpha
                g = g * invTintAlpha + tint.g * tintAlpha
                b = b * invTintAlpha + tint.b * tintAlpha

                // Diagonal specular highlight rim along the inner perimeter
                if (rimOpacity > 0f && rimWidth > 0f && sdf >= -rimWidth - 1f && sdf <= 0.5f) {
                    val innerDist = -sdf
                    val rimMask = (1f - abs(innerDist - rimWidth * 0.5f) / max(0.5f, rimWidth * 0.5f + 0.75f))
                        .coerceIn(0f, 1f)
                    val diagBias = (1f - ((px + py) * invDiag * 0.75f)).coerceIn(0.28f, 1f)
                    val highlightAlpha = rimMask * rimOpacity * diagBias
                    val invH = 1f - highlightAlpha
                    val specValue = if (isDark) 235f else 255f
                    r = r * invH + specValue * highlightAlpha
                    g = g * invH + specValue * highlightAlpha
                    b = b * invH + specValue * highlightAlpha
                }

                val outA = if (config.showDeviceFrame && sdf > -0.5f) {
                    val edgeCoverage = (0.5f - sdf).coerceIn(0f, 1f)
                    (a * edgeCoverage).toInt().coerceIn(0, 255)
                } else {
                    max(a, (tintAlpha * 255f).toInt()).coerceIn(0, 255)
                }

                buffer.setPixel(
                    x0 + rx,
                    y0 + ry,
                    RgbaColor(
                        r = r.toInt().coerceIn(0, 255),
                        g = g.toInt().coerceIn(0, 255),
                        b = b.toInt().coerceIn(0, 255),
                        a = outA
                    )
                )
            }
        }

        // 6. Optional platform preview chrome indicator
        if (config.showDeviceFrame) {
            drawPlatformChromeOverlay(buffer, x0, y0, rw, rh, config.platform, isDark)
        }
    }

    private fun drawPlatformChromeOverlay(
        buffer: ImageBuffer,
        x0: Int,
        y0: Int,
        rw: Int,
        rh: Int,
        platform: LiquidGlassPlatform,
        isDark: Boolean
    ) {
        when (platform) {
            LiquidGlassPlatform.IOS -> {
                if (rw < 80 || rh < 40) return
                val pillW = min(rw / 3, 96)
                val pillH = 16
                val px0 = x0 + (rw - pillW) / 2
                val py0 = y0 + 8
                val pillColor = RgbaColor(12, 12, 16, 235)
                val radius = pillH * 0.5f
                for (dy in 0 until pillH) {
                    for (dx in 0 until pillW) {
                        val sdf = roundedRectSdf(dx + 0.5f, dy + 0.5f, pillW.toFloat(), pillH.toFloat(), radius)
                        if (sdf <= 0f) {
                            buffer.setPixel(px0 + dx, py0 + dy, pillColor)
                        }
                    }
                }
            }
            LiquidGlassPlatform.IPADOS -> {
                if (rw < 100 || rh < 40) return
                val barW = min(rw / 3, 120)
                val barH = 4
                val bx0 = x0 + (rw - barW) / 2
                val by0 = y0 + rh - 10
                val barColor = if (isDark) RgbaColor(235, 238, 245, 190) else RgbaColor(30, 34, 42, 150)
                for (dy in 0 until barH) {
                    for (dx in 0 until barW) {
                        buffer.setPixel(bx0 + dx, by0 + dy, barColor)
                    }
                }
            }
            LiquidGlassPlatform.MACOS -> {
                if (rw < 90 || rh < 32) return
                val dotColors = arrayOf(
                    RgbaColor(255, 95, 86, 245),
                    RgbaColor(255, 189, 46, 245),
                    RgbaColor(39, 201, 63, 245)
                )
                val centerY = y0 + 14
                val r = 5
                val rSq = r * r
                for (i in dotColors.indices) {
                    val cx = x0 + 16 + i * 18
                    val color = dotColors[i]
                    for (dy in -r..r) {
                        for (dx in -r..r) {
                            if (dx * dx + dy * dy <= rSq) {
                                buffer.setPixel(cx + dx, centerY + dy, color)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun roundedRectSdf(px: Float, py: Float, width: Float, height: Float, radius: Float): Float {
        val halfW = width * 0.5f
        val halfH = height * 0.5f
        val qx = abs(px - halfW) - (halfW - radius)
        val qy = abs(py - halfH) - (halfH - radius)
        val ox = max(qx, 0f)
        val oy = max(qy, 0f)
        val outside = sqrt(ox * ox + oy * oy)
        val inside = min(max(qx, qy), 0f)
        return outside + inside - radius
    }

    private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val window = radius * 2 + 1
        for (y in 0 until h) {
            val rowOff = y * w
            var sum = src[rowOff] * (radius + 1)
            for (i in 1..radius) {
                sum += src[rowOff + min(i, w - 1)]
            }
            for (x in 0 until w) {
                dst[rowOff + x] = sum / window
                val addIdx = min(x + radius + 1, w - 1)
                val subIdx = max(x - radius, 0)
                sum += src[rowOff + addIdx] - src[rowOff + subIdx]
            }
        }
    }

    private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val window = radius * 2 + 1
        for (x in 0 until w) {
            var sum = src[x] * (radius + 1)
            for (i in 1..radius) {
                sum += src[min(i, h - 1) * w + x]
            }
            for (y in 0 until h) {
                dst[y * w + x] = sum / window
                val addRow = min(y + radius + 1, h - 1)
                val subRow = max(y - radius, 0)
                sum += src[addRow * w + x] - src[subRow * w + x]
            }
        }
    }
}
