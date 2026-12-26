package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

private fun makeCheckerboardBuffer(width: Int, height: Int): ImageBuffer {
    val buf = ImageBuffer(width, height)
    for (y in 0 until height) {
        for (x in 0 until width) {
            val isLight = ((x / 8) + (y / 8)) % 2 == 0
            buf.setPixel(
                x,
                y,
                if (isLight) RgbaColor(220, 70, 60, 255) else RgbaColor(20, 90, 210, 255)
            )
        }
    }
    return buf
}

@JestSuite
val liquidGlassSimulationSuite: JestSuiteNode = jestSuite("LiquidGlassSimulationTest") {

    it("provides distinct platform presets for iOS, iPadOS, and macOS") {
        val ios = LiquidGlassConfig.forPlatform(LiquidGlassPlatform.IOS)
        val ipados = LiquidGlassConfig.forPlatform(LiquidGlassPlatform.IPADOS)
        val macos = LiquidGlassConfig.forPlatform(LiquidGlassPlatform.MACOS)

        expect(ios.platform).toEqual(LiquidGlassPlatform.IOS)
        expect(ipados.platform).toEqual(LiquidGlassPlatform.IPADOS)
        expect(macos.platform).toEqual(LiquidGlassPlatform.MACOS)

        expect(ios.cornerRadiusPx > ipados.cornerRadiusPx).toEqual(true)
        expect(ipados.cornerRadiusPx > macos.cornerRadiusPx).toEqual(true)
        expect(ios.blurRadiusPx < ipados.blurRadiusPx).toEqual(true)
        expect(ipados.blurRadiusPx < macos.blurRadiusPx).toEqual(true)
    }

    it("resolves adaptive light and dark glass mode from explicit flag or session theme") {
        val autoCfg = LiquidGlassConfig.forPlatform(LiquidGlassPlatform.IOS)
        expect(autoCfg.resolveEffectiveDarkMode(ThemeMode.DARK)).toEqual(true)
        expect(autoCfg.resolveEffectiveDarkMode(ThemeMode.LIGHT)).toEqual(false)
        expect(autoCfg.resolveEffectiveDarkMode(null)).toEqual(false)

        val forcedDark = LiquidGlassConfig.forPlatform(LiquidGlassPlatform.MACOS, darkMode = true)
        expect(forcedDark.resolveEffectiveDarkMode(ThemeMode.LIGHT)).toEqual(true)

        val forcedLight = LiquidGlassConfig.forPlatform(LiquidGlassPlatform.IPADOS, darkMode = false)
        expect(forcedLight.resolveEffectiveDarkMode(ThemeMode.DARK)).toEqual(false)

        expect(autoCfg.resolveGlassTint(isDark = false)).toEqual(LiquidGlassConfig.DEFAULT_LIGHT_TINT)
        expect(autoCfg.resolveGlassTint(isDark = true)).toEqual(LiquidGlassConfig.DEFAULT_DARK_TINT)
    }

    it("rejects invalid negative blur or out-of-range optical parameters") {
        expect { LiquidGlassConfig(blurRadiusPx = -1) }.toThrow()
        expect { LiquidGlassConfig(tintOpacity = 1.5f) }.toThrow()
        expect { LiquidGlassConfig(tintOpacity = -0.1f) }.toThrow()
        expect { LiquidGlassConfig(specularRimOpacity = 1.2f) }.toThrow()
        expect { LiquidGlassConfig(specularRimWidthPx = -2f) }.toThrow()
        expect { LiquidGlassConfig(refractionStrength = -0.5f) }.toThrow()
        expect { LiquidGlassConfig(saturationBoost = 4f) }.toThrow()
        expect { LiquidGlassConfig(cornerRadiusPx = -1f) }.toThrow()
    }

    it("leaves buffer untouched when config is disabled") {
        val src = makeCheckerboardBuffer(64, 64)
        val disabled = LiquidGlassConfig(enabled = false)
        val preview = LiquidGlassRenderer.renderPreview(src, disabled, isDark = false)

        var anyDiff = false
        for (y in 0 until 64) {
            for (x in 0 until 64) {
                if (preview.getPixel(x, y) != src.getPixel(x, y)) {
                    anyDiff = true
                    break
                }
            }
        }
        expect(anyDiff).toEqual(false)
    }

    it("applies frosted blur and adaptive light vs dark tint without mutating source in renderPreview") {
        val src = makeCheckerboardBuffer(96, 96)
        val cfg = LiquidGlassConfig.forPlatform(LiquidGlassPlatform.IOS)

        val lightOut = LiquidGlassRenderer.renderPreview(src, cfg, isDark = false)
        val darkOut = LiquidGlassRenderer.renderPreview(src, cfg, isDark = true)

        // Original buffer remains unchanged
        expect(src.getPixel(0, 0)).toEqual(RgbaColor(220, 70, 60, 255))

        // Frosted blur softens high-contrast transition between adjacent checkerboard cells inside the glass interior
        val origEdgeDelta = abs(src.getPixel(39, 44).r - src.getPixel(40, 44).r)
        val blurredEdgeDelta = abs(lightOut.getPixel(39, 44).r - lightOut.getPixel(40, 44).r)
        expect(blurredEdgeDelta < origEdgeDelta).toEqual(true)

        // Light glass produces brighter average luminance than dark glass
        val lightCenter = lightOut.getPixel(48, 48)
        val darkCenter = darkOut.getPixel(48, 48)
        val lightLum = lightCenter.r + lightCenter.g + lightCenter.b
        val darkLum = darkCenter.r + darkCenter.g + darkCenter.b
        expect(lightLum > darkLum).toEqual(true)
    }

    it("applies Liquid Glass effect strictly inside the requested sub-region") {
        val src = makeCheckerboardBuffer(80, 80)
        val region = Rect(16, 16, 48, 48)
        val cfg = LiquidGlassConfig.forPlatform(LiquidGlassPlatform.IPADOS)
        val out = LiquidGlassRenderer.renderPreview(src, cfg, isDark = true, region = region)

        // Outside pixels stay untouched
        expect(out.getPixel(2, 2)).toEqual(src.getPixel(2, 2))
        expect(out.getPixel(75, 75)).toEqual(src.getPixel(75, 75))

        // Inside pixels are transformed
        expect(out.getPixel(40, 40) != src.getPixel(40, 40)).toEqual(true)
    }

    it("renders platform preview chrome overlays when showDeviceFrame is enabled") {
        val bg = ImageBuffer(160, 120).fill(RgbaColor(40, 100, 180, 255))

        val iosPreview = LiquidGlassRenderer.renderPreview(
            source = bg,
            config = LiquidGlassConfig.forPlatform(LiquidGlassPlatform.IOS, showDeviceFrame = true),
            isDark = false
        )
        // Corner pixel is masked transparent outside iOS rounded bezel
        expect(iosPreview.getPixel(0, 0).a).toEqual(0)
        // Dynamic island pill region near top-center is dark
        val islandPx = iosPreview.getPixel(80, 14)
        expect(islandPx.r < 30 && islandPx.g < 30 && islandPx.b < 30).toEqual(true)

        val ipadosPreview = LiquidGlassRenderer.renderPreview(
            source = bg,
            config = LiquidGlassConfig.forPlatform(LiquidGlassPlatform.IPADOS, showDeviceFrame = true),
            isDark = true
        )
        // Bottom home indicator bar pixel differs from surrounding glass
        expect(ipadosPreview.getPixel(80, 112) != ipadosPreview.getPixel(80, 90)).toEqual(true)

        val macosPreview = LiquidGlassRenderer.renderPreview(
            source = bg,
            config = LiquidGlassConfig.forPlatform(LiquidGlassPlatform.MACOS, showDeviceFrame = true),
            isDark = false
        )
        // Red traffic-light dot at (16, 14) has dominant red channel
        val redDot = macosPreview.getPixel(16, 14)
        expect(redDot.r > 200 && redDot.g < 140).toEqual(true)
    }
}
