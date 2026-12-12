package com.nexustools.genericui.ext.imageprocessing.context2d

import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI
import kotlin.math.roundToInt

@JestSuite
val scalableVectorFontEngineSuite: JestSuiteNode = jestSuite("ScalableVectorFontEngineTest") {

    it("measures every ASCII glyph, UI symbol, fallback glyph, variant caps, stretch, alignment, and baseline") {
        val allPrintableAscii = buildString {
            for (code in 0x20..0x7E) append(code.toChar())
        }
        val uiSymbols = "•▶▼◀▲✓×—–…Δ"
        val unsupported = "Ω漢字★"

        val fullMetrics = ScalableVectorFontEngine.measureText(
            text = allPrintableAscii + uiSymbols + unsupported,
            fontSizePx = 18f,
            letterSpacingPx = 1.5f,
            wordSpacingPx = 3f
        )
        expect(fullMetrics.width > 500f).toBe(true)
        expect(fullMetrics.fontBoundingBoxAscent > 0f).toBe(true)
        expect(fullMetrics.fontBoundingBoxDescent > 0f).toBe(true)
        expect(fullMetrics.actualBoundingBoxRight > 500f).toBe(true)

        // Clamp fontSizePx < 4f, empty text, and space-only text
        val emptyMetrics = ScalableVectorFontEngine.measureText(text = "", fontSizePx = 2f)
        expect(emptyMetrics.width).toEqual(0f)
        expect(emptyMetrics.actualBoundingBoxLeft).toEqual(0f)

        val spaceMetrics = ScalableVectorFontEngine.measureText(text = "   ", fontSizePx = 16f, wordSpacingPx = 4f)
        expect(spaceMetrics.width > 12f).toBe(true)

        // All variant caps modes
        for (caps in ImageBufferFontVariantCaps.entries) {
            val m = ScalableVectorFontEngine.measureText(
                text = "AbCd1!",
                fontSizePx = 20f,
                fontVariantCaps = caps
            )
            expect(m.width > 0f).toBe(true)
        }

        // All font stretches
        val ultraCondensed = ScalableVectorFontEngine.measureText(
            text = "Stretch",
            fontSizePx = 20f,
            fontStretch = ImageBufferFontStretch.ULTRA_CONDENSED
        )
        val ultraExpanded = ScalableVectorFontEngine.measureText(
            text = "Stretch",
            fontSizePx = 20f,
            fontStretch = ImageBufferFontStretch.ULTRA_EXPANDED
        )
        expect(ultraExpanded.width > ultraCondensed.width * 2f).toBe(true)

        // All alignments x directions
        for (dir in ImageBufferTextDirection.entries) {
            for (align in ImageBufferTextAlign.entries) {
                val m = ScalableVectorFontEngine.measureText(
                    text = "Align",
                    fontSizePx = 16f,
                    textAlign = align,
                    direction = dir
                )
                expect(m.width > 0f).toBe(true)
            }
        }

        // All baselines
        for (baseline in ImageBufferTextBaseline.entries) {
            val m = ScalableVectorFontEngine.measureText(
                text = "Baseline",
                fontSizePx = 24f,
                textBaseline = baseline
            )
            expect(m.emHeightAscent + m.emHeightDescent > 18f).toBe(true)
        }
    }

    it("evaluates analytical SDF sampleGlyphCoverage across styles, weights, and empty/fallback glyphs") {
        // Space has no segments -> 0f
        expect(ScalableVectorFontEngine.sampleGlyphCoverage(' ', 0.2f, 0.5f)).toEqual(0f)

        // Center of 'I' vertical stem (x=0.17, y=0.50) is inside the stroke
        val hitNormal = ScalableVectorFontEngine.sampleGlyphCoverage('I', 0.17f, 0.50f, fontWeight = 400)
        val missFar = ScalableVectorFontEngine.sampleGlyphCoverage('I', 0.90f, 0.50f, fontWeight = 400)
        expect(hitNormal > 0.9f).toBe(true)
        expect(missFar).toEqual(0f)

        // Heavier font weight expands stroke radius
        val lightEdge = ScalableVectorFontEngine.sampleGlyphCoverage('I', 0.225f, 0.50f, fontWeight = 100, feather = 0.01f)
        val heavyEdge = ScalableVectorFontEngine.sampleGlyphCoverage('I', 0.225f, 0.50f, fontWeight = 900, feather = 0.01f)
        expect(heavyEdge > lightEdge).toBe(true)

        // Italic & Oblique shear shifts top strokes rightward relative to baseline
        val italicShifted = ScalableVectorFontEngine.sampleGlyphCoverage(
            'I',
            0.17f + (0.86f - 0.16f) * 0.18f,
            0.16f,
            fontStyle = ImageBufferFontStyle.ITALIC
        )
        val obliqueShifted = ScalableVectorFontEngine.sampleGlyphCoverage(
            'I',
            0.17f + (0.86f - 0.16f) * 0.22f,
            0.16f,
            fontStyle = ImageBufferFontStyle.OBLIQUE
        )
        expect(italicShifted > 0.8f).toBe(true)
        expect(obliqueShifted > 0.8f).toBe(true)

        // Fallback box glyph for unmapped char
        val fallbackHit = ScalableVectorFontEngine.sampleGlyphCoverage('Ω', 0.10f, 0.50f)
        expect(fallbackHit > 0.8f).toBe(true)
    }

    it("rasterizes every glyph onto DefaultCpuImageBuffer via cached mask path, strokeMode, maxWidth, and cache eviction") {
        val allChars = buildString {
            for (code in 0x20..0x7E) append(code.toChar())
            append("•▶▼◀▲✓×—–…ΔΩ")
        }

        // Render all glyphs in chunks onto a real ImageBuffer using cached pure translation/scale path
        val surface = DefaultCpuImageBuffer(width = 360, height = 220)
        val chunkSize = 24
        var row = 0
        var idx = 0
        while (idx < allChars.length) {
            val end = minOf(allChars.length, idx + chunkSize)
            val chunk = allChars.substring(idx, end)
            val baselineY = 26f + row * 28f
            ScalableVectorFontEngine.renderText(
                text = chunk,
                x = 8f,
                y = baselineY,
                maxWidth = 340f,
                fontSizePx = 16f,
                fontWeight = if (row % 2 == 0) 400 else 700,
                fontStyle = if (row % 3 == 0) ImageBufferFontStyle.NORMAL else ImageBufferFontStyle.ITALIC,
                fontStretch = ImageBufferFontStretch.CONDENSED,
                fontVariantCaps = if (row == 1) ImageBufferFontVariantCaps.SMALL_CAPS else ImageBufferFontVariantCaps.NORMAL,
                letterSpacingPx = 0.5f,
                wordSpacingPx = 2f,
                surfaceWidth = surface.width,
                surfaceHeight = surface.height
            ) { px, py, cov, isShadow, _, _ ->
                if (!isShadow) {
                    val alpha = (cov * 255f).roundToInt().coerceIn(0, 255)
                    val cur = surface.getPixel(px, py)
                    if (alpha > cur.a) {
                        surface.setPixel(px, py, RgbaColor(240, 240, 255, alpha))
                    }
                }
            }
            idx = end
            row++
        }

        var paintedPixels = 0
        for (y in 0 until surface.height) {
            for (x in 0 until surface.width) {
                if (surface.getPixel(x, y).a > 0) paintedPixels++
            }
        }
        expect(paintedPixels > 500).toBe(true)

        // Stroke mode + non-antialiased mask path + translated/scaled matrix
        var strokePixels = 0
        ScalableVectorFontEngine.renderText(
            text = "ABcd09!@#",
            x = 10f,
            y = 40f,
            fontSizePx = 24f,
            transform = ImageBufferMatrix2D.IDENTITY.translate(4f, 4f).scale(1.2f, 1.2f),
            strokeMode = true,
            strokeLineWidth = 2f,
            antialias = false,
            surfaceWidth = 240,
            surfaceHeight = 80
        ) { _, _, cov, isShadow, _, _ ->
            if (!isShadow && cov > 0f) strokePixels++
        }
        expect(strokePixels > 50).toBe(true)

        // Trigger maskCache eviction (> 512 entries) cleanly
        var cacheSweepCount = 0
        for (sz in 10..17) {
            ScalableVectorFontEngine.renderText(
                text = allChars.substring(0, 72),
                x = 4f,
                y = 20f,
                fontSizePx = sz.toFloat(),
                fontWeight = if (sz % 2 == 0) 300 else 800,
                surfaceWidth = 100,
                surfaceHeight = 40
            ) { _, _, cov, _, _, _ ->
                if (cov > 0f) cacheSweepCount++
            }
        }
        expect(cacheSweepCount > 100).toBe(true)
    }

    it("exercises analytical rotated/skewed rendering, Gaussian shadows, strokeMode, and clipping bounds") {
        // Early return cases
        var called = 0
        ScalableVectorFontEngine.renderText("", 0f, 0f, fontSizePx = 16f, surfaceWidth = 32, surfaceHeight = 32) { _, _, _, _, _, _ -> called++ }
        ScalableVectorFontEngine.renderText("A", 0f, 0f, fontSizePx = 16f, surfaceWidth = 0, surfaceHeight = 32) { _, _, _, _, _, _ -> called++ }
        ScalableVectorFontEngine.renderText("A", 0f, 0f, fontSizePx = 16f, surfaceWidth = 32, surfaceHeight = 0) { _, _, _, _, _, _ -> called++ }
        // Off-surface coordinates clipped out cleanly
        ScalableVectorFontEngine.renderText("Offscreen", -500f, -500f, fontSizePx = 16f, surfaceWidth = 32, surfaceHeight = 32) { _, _, _, _, _, _ -> called++ }
        expect(called).toEqual(0)

        // Rotated transform forces analytical path; shadow triggers shadow pass + main pass
        val rotated = ImageBufferMatrix2D.IDENTITY.translate(70f, 70f).rotate((PI / 6.0).toFloat())
        var shadowCount = 0
        var glyphCount = 0
        ScalableVectorFontEngine.renderText(
            text = "Hello •✓",
            x = -20f,
            y = 0f,
            maxWidth = 60f,
            fontSizePx = 22f,
            fontWeight = 700,
            fontStyle = ImageBufferFontStyle.OBLIQUE,
            fontStretch = ImageBufferFontStretch.EXPANDED,
            fontVariantCaps = ImageBufferFontVariantCaps.ALL_SMALL_CAPS,
            textAlign = ImageBufferTextAlign.CENTER,
            textBaseline = ImageBufferTextBaseline.MIDDLE,
            direction = ImageBufferTextDirection.RTL,
            transform = rotated,
            strokeMode = true,
            strokeLineWidth = 1.8f,
            antialias = true,
            shadowBlur = 3f,
            shadowColor = RgbaColor(0, 0, 0, 180),
            shadowOffsetX = 4f,
            shadowOffsetY = 4f,
            surfaceWidth = 160,
            surfaceHeight = 160
        ) { _, _, cov, isShadow, _, _ ->
            if (cov > 0f) {
                if (isShadow) shadowCount++ else glyphCount++
            }
        }
        expect(shadowCount > 20).toBe(true)
        expect(glyphCount > 20).toBe(true)

        // Singular transform (zero determinant) falls back cleanly in analytical path
        var singularFillCount = 0
        ScalableVectorFontEngine.renderText(
            text = "I",
            x = 0f,
            y = 0f,
            fontSizePx = 16f,
            transform = ImageBufferMatrix2D(0f, 0f, 0f, 0f, 10f, 20f),
            antialias = false,
            surfaceWidth = 64,
            surfaceHeight = 64
        ) { _, _, _, _, _, _ -> singularFillCount++ }
        expect(singularFillCount).toEqual(0)
    }
}
