package com.nexustools.genericui.ext.canvas2d

import com.nexustools.genericui.component.media.CurveEditor
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.geometry.Point
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val printableCanvasAndTextLayoutSuite: JestSuiteNode = jestSuite("PrintableCanvasAndTextLayoutTest") {

    it("testCanvasTextLayoutHelperFillTextFittedAndAlignmentAndTruncation", timeoutMs = 15_000L) {
        val buf = Canvas2DExtension.createImageBuffer(width = 200, height = 80)
        val ctx = buf.getContext()

        val emptySize = CanvasTextLayoutHelper.fillTextFitted(
            ctx = ctx,
            text = "",
            bounds = Rect(0, 0, 100, 40),
            initialFontSizePx = 28f
        )
        expect(emptySize).toEqual(28f)

        var truncations = 0
        val fittedSize = CanvasTextLayoutHelper.fillTextFitted(
            ctx = ctx,
            text = "Very Long Heading That Must Shrink To Fit Narrow Bounds",
            bounds = Rect(10, 10, 90, 40),
            initialFontSizePx = 32f,
            minFontSizePx = 10f,
            horizontalAlign = TextAlignment.CENTER,
            verticalCenter = true,
            customTruncator = { s ->
                truncations++
                if (truncations == 1 && s.length > 20) s.substring(0, 20) else s
            }
        )
        expect(truncations >= 1).toBe(true)
        expect(fittedSize <= 32f && fittedSize >= 10f).toBe(true)

        val endSize = CanvasTextLayoutHelper.fillTextFitted(
            ctx = ctx,
            text = "Right",
            bounds = Rect(10, 40, 180, 30),
            initialFontSizePx = 16f,
            horizontalAlign = TextAlignment.END,
            verticalCenter = false,
            italic = true,
            fontWeight = 700
        )
        expect(endSize).toEqual(16f)
        expect(buf.readPixelsRgba(0, 0, 200, 80).any { it != 0.toByte() }).toBe(true)
        buf.dispose()
    }

    it("testCanvasTextLayoutHelperFillTextAreaWithOverflowAndInlineItalics", timeoutMs = 15_000L) {
        val buf = Canvas2DExtension.createImageBuffer(width = 160, height = 90)
        val ctx = buf.getContext()

        // Empty or zero-sized bounds return empty overflow
        expect(
            CanvasTextLayoutHelper.fillTextAreaWithOverflow(
                ctx = ctx,
                text = "",
                bounds = Rect(0, 0, 100, 60)
            )
        ).toEqual("")
        expect(
            CanvasTextLayoutHelper.fillTextAreaWithOverflow(
                ctx = ctx,
                text = "Hello",
                bounds = Rect(0, 0, 0, 60)
            )
        ).toEqual("")

        // Multi-paragraph text with blank lines & *italic* spans overflowing a short box
        val sampleText = "First *italicized* line of text.\n\nSecond paragraph has enough words to overflow the short height of this box easily."
        val overflow = CanvasTextLayoutHelper.fillTextAreaWithOverflow(
            ctx = ctx,
            text = sampleText,
            bounds = Rect(4, 4, 140, 48),
            fontSizePx = 16f,
            lineHeightMultiplier = 1.25f
        )
        expect(overflow.isNotEmpty()).toBe(true)
        expect(overflow.contains("overflow") || overflow.contains("Second")).toBe(true)

        // Short text fits completely with empty overflow
        val noOverflow = CanvasTextLayoutHelper.fillTextAreaWithOverflow(
            ctx = ctx,
            text = "Short *fit* text",
            bounds = Rect(4, 4, 150, 80),
            fontSizePx = 14f
        )
        expect(noOverflow).toEqual("")
        buf.dispose()
    }

    it("testPrintableCanvasDocumentPagesOverflowAndMultiUpGrid", timeoutMs = 15_000L) {
        val doc = PrintableCanvasDocument(pageWidthPx = 320, pageHeightPx = 420)
        expect(doc.hasClass("printable-canvas-document")).toBe(true)
        expect(doc.pages.isEmpty()).toBe(true)

        val bgBytes = ByteArray(20 * 20 * 4) { (-1).toByte() }
        val bg = ImageBuffer(20, 20, PixelFormat.RGBA_8888, bytes = bgBytes)

        val page1 = doc.createPage(backgroundImage = bg) { ctx ->
            ctx.setFillColor(RgbaColor(20, 40, 80, 255))
            ctx.fillRect(0f, 0f, 100f, 50f)
        }
        expect(doc.pages.size).toEqual(1)
        expect(page1.hasClass("printable-page")).toBe(true)
        expect(page1.hasClass("d-block")).toBe(false)
        expect(page1.hasClass("w-100")).toBe(false)

        // Overflow text continuation pages
        var headerPages = 0
        val longBody = List(40) { "word$it" }.joinToString(" ")
        val overflowPages = doc.createOverflowTextPages(
            initialOverflowText = longBody,
            textBounds = Rect(10, 20, 200, 90),
            backgroundImage = bg,
            fontSizePx = 24f,
            maxContinuationPages = 6
        ) { _, _ ->
            headerPages++
        }
        expect(overflowPages.size >= 2).toBe(true)
        expect(headerPages).toEqual(overflowPages.size)

        // Multi-up grid including empty list & continuation items across pages
        expect(
            doc.renderMultiUpGrid(emptyList<String>()) { _, _, _ -> null }.isEmpty()
        ).toBe(true)
        doc.clearPages()
        expect(doc.pages.isEmpty()).toBe(true)

        val renderedCells = mutableListOf<Pair<Rect, String>>()
        val gridPages = doc.renderMultiUpGrid(
            items = listOf(longBody, "Second item"),
            columns = 1,
            rows = 1
        ) { ctx, cellBounds, itemText ->
            renderedCells.add(cellBounds to itemText)
            val overflow = CanvasTextLayoutHelper.fillTextAreaWithOverflow(
                ctx = ctx,
                text = itemText,
                bounds = Rect(cellBounds.x + 12, cellBounds.y + 20, cellBounds.width - 24, 90),
                fontSizePx = 24f,
                color = RgbaColor.BLACK
            )
            overflow.takeIf { it.isNotEmpty() && it != itemText }
        }
        expect(gridPages.size >= 3).toBe(true)
        expect(renderedCells.first().first).toEqual(Rect(0, 0, 320, 420))
        expect(renderedCells.last().second).toEqual("Second item")

        var printedPageCount = 0
        doc.onPrintRequested = { pages -> printedPageCount = pages.size }
        doc.printDocument()
        expect(doc.printCount).toEqual(1)
        expect(printedPageCount).toEqual(doc.pages.size)
    }

    it("testCurveEditorSamplingLutAndRendering", timeoutMs = 15_000L) {
        val editor = CurveEditor(width = 120, height = 120)
        var callbackCount = 0
        editor.onCurveChanged = { _, _ -> callbackCount++ }
        editor.controlPoint1 = Point(-0.5f, 0.25f) // x clamped to 0.0
        editor.controlPoint2 = Point(1.5f, 0.75f)  // x clamped to 1.0
        expect(editor.controlPoint1.x).toEqual(0f)
        expect(editor.controlPoint2.x).toEqual(1f)
        expect(callbackCount).toEqual(2)

        expect(editor.sampleCurveY(0f)).toEqual(0f)
        expect(editor.sampleCurveY(1f)).toEqual(1f)
        val mid = editor.sampleCurveY(0.5f)
        expect(mid > 0.4f && mid < 0.6f).toBe(true)

        val lut = editor.sampleLut(16)
        expect(lut.size).toEqual(16)
        expect(lut.first()).toEqual(0f)
        expect(lut.last()).toEqual(1f)

        editor.dispatchVBlankFrame(16.0)
        val rgba = editor.imageBuffer.readPixelsRgba(0, 0, 120, 120)
        expect(rgba.any { it != 0.toByte() }).toBe(true)
    }
}
