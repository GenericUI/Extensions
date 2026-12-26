package com.nexustools.genericui.ext.imageprocessing.context2d

import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webImageBuffer2DContextSuite: JestSuiteNode = jestSuite("WebImageBuffer2DContextTest") {

    it("testWebImageBufferSurfacePeerToDataUrlAndPixelSync") {

        val buffer = WebImageBuffer(width = 120, height = 80, initialAntialias = true)
        expect(buffer.surfaceElement.tagName).toEqual("canvas")
        expect(buffer.surfaceElement.getAttribute("width")).toEqual("120")
        expect(buffer.surfaceElement.getAttribute("height")).toEqual("80")
        expect(buffer.surfaceElement.getAttribute("data-context-2d")).toEqual("true")
        expect(buffer.surfaceElement.getAttribute("data-antialias")).toEqual("true")

        val peer = buffer.nativeSurfacePeer
        expect(peer).toBeNotNull(); if (peer == null) throw AssertionError("Expected peer to be non-null")
        if (!WebImageBuffer2DBridge.isBrowserCanvasSupported) {
            expect(peer === buffer.surfaceElement).toBe(true)
        }

        val dataUrl = buffer.toDataUrl("image/webp")
        expect(buffer.surfaceElement.getAttribute("data-last-export-mime")).toEqual("image/webp")
        if (!WebImageBuffer2DBridge.isBrowserCanvasSupported) {
            expect(dataUrl).toBeNull()
        } else {
            expect(dataUrl).toBeNotNull(); if (dataUrl == null) throw AssertionError("Expected dataUrl to be non-null")
            expect(dataUrl.startsWith("data:")).toBe(true)
        }

        val prevVersion = buffer.modificationVersion
        buffer.setPixel(10, 15, RgbaColor(200, 100, 50, 255))
        expect(buffer.modificationVersion > prevVersion).toBe(true)
        val px = buffer.getPixel(10, 15)
        expect(px.r).toEqual(200)
        expect(px.g).toEqual(100)
        expect(px.b).toEqual(50)
        expect(px.a).toEqual(255)

        val copied = buffer.copy()
        expect(copied.width).toEqual(120)
        expect(copied.height).toEqual(80)
        expect(copied.getPixel(10, 15).r).toEqual(200)

        val bgraBuf = WebImageBuffer(width = 16, height = 16, pixelFormat = PixelFormat.BGRA_8888)
        bgraBuf.setPixel(2, 3, RgbaColor(10, 20, 30, 255))
        val convertedRgba = bgraBuf.toRgba8888()
        expect(convertedRgba.pixelFormat).toEqual(PixelFormat.RGBA_8888)
        expect(convertedRgba.getPixel(2, 3).r).toEqual(10)
        expect(convertedRgba.getPixel(2, 3).g).toEqual(20)
        expect(convertedRgba.getPixel(2, 3).b).toEqual(30)

    }


    it("testWebImageBuffer2DContextDrawingOperations") {

        val buffer = WebImageBuffer(width = 160, height = 120)
        val ctx = buffer.getContext()
        val el = buffer.surfaceElement

        // 1. fillRect
        ctx.setFillColor(RgbaColor(255, 64, 32, 255))
        ctx.fillRect(10f, 10f, 40f, 30f)
        expect(el.getAttribute("data-last-op")).toEqual("fillRect")
        expect(el.getAttribute("data-fill-style")).toEqual("rgba(255,64,32,1)")
        val filledPixel = buffer.getPixel(25, 25)
        expect(filledPixel.r).toEqual(255)
        expect(filledPixel.g).toEqual(64)
        expect(filledPixel.b).toEqual(32)

        // 2. strokeRect
        ctx.setStrokeColor(RgbaColor(0, 180, 255, 255))
        ctx.lineWidth = 4f
        ctx.lineCap = ImageBufferLineCap.ROUND
        ctx.lineJoin = ImageBufferLineJoin.BEVEL
        ctx.strokeRect(60f, 10f, 30f, 30f)
        expect(el.getAttribute("data-last-op")).toEqual("strokeRect")
        expect(el.getAttribute("data-stroke-style")).toEqual("rgba(0,180,255,1)")
        expect(el.getAttribute("data-line-width")?.substringBefore('.')).toEqual("4")
        val strokedPixel = buffer.getPixel(60, 25)
        expect(strokedPixel.g).toEqual(180)
        expect(strokedPixel.b).toEqual(255)

        // 3. fillText, strokeText & measureText
        ctx.setFont(fontFamily = "monospace", fontSizePx = 18f, fontWeight = 700, italic = true)
        ctx.textAlign = ImageBufferTextAlign.LEFT
        ctx.textBaseline = ImageBufferTextBaseline.TOP
        val metrics = ctx.measureText("Canvas2D")
        expect(metrics.width > 0f).toBe(true)
        expect(el.getAttribute("data-last-measure-text")).toEqual("Canvas2D")
        expect(el.getAttribute("data-font")?.replace(".0px", "px")).toEqual("italic 700 18px monospace")

        ctx.setFillColor(RgbaColor.WHITE)
        ctx.fillText("Hello Web", 12f, 60f)
        expect(el.getAttribute("data-last-op")).toEqual("fillText")
        expect(el.getAttribute("data-last-text")).toEqual("Hello Web")

        ctx.setStrokeColor(RgbaColor.GREEN)
        ctx.strokeText("Outline", 12f, 85f, 120f)
        expect(el.getAttribute("data-last-op")).toEqual("strokeText")
        expect(el.getAttribute("data-last-text")).toEqual("Outline")

        // 4. drawImage with both WebImageBuffer (nativeSurfacePeer) and common ImageBuffer (RGBA bytes)
        val srcWebBuffer = WebImageBuffer(width = 20, height = 20)
        srcWebBuffer.fill(RgbaColor(12, 220, 90, 255))
        ctx.drawImage(srcWebBuffer, 100f, 10f)
        expect(el.getAttribute("data-last-op")).toEqual("drawImage")
        val drawnWebPx = buffer.getPixel(110, 20)
        expect(drawnWebPx.r).toEqual(12)
        expect(drawnWebPx.g).toEqual(220)
        expect(drawnWebPx.b).toEqual(90)

        val srcCpuBuffer = com.nexustools.genericui.image.ImageBuffer(width = 16, height = 16).apply {
            fill(RgbaColor(210, 40, 190, 255))
        }
        ctx.drawImage(srcCpuBuffer, 100f, 50f, 24f, 24f)
        expect(el.getAttribute("data-last-op")).toEqual("drawImage")
        val drawnCpuPx = buffer.getPixel(112, 62)
        expect(drawnCpuPx.r).toEqual(210)
        expect(drawnCpuPx.g).toEqual(40)
        expect(drawnCpuPx.b).toEqual(190)

        // 5. clearRect & resize preservation
        ctx.clearRect(10f, 10f, 40f, 30f)
        expect(el.getAttribute("data-last-op")).toEqual("clearRect")
        expect(buffer.getPixel(25, 25).a).toEqual(0)

        buffer.resize(200, 150)
        expect(buffer.width).toEqual(200)
        expect(buffer.height).toEqual(150)
        expect(el.getAttribute("width")).toEqual("200")
        expect(el.getAttribute("height")).toEqual("150")
        expect(buffer.getPixel(110, 20).g).toEqual(220)

    }

    it("testWebImageBuffer2DContextForwardsLineDashAndOffsetNatively") {
        val buffer = WebImageBuffer(width = 160, height = 80)
        val ctx = buffer.getContext()
        val el = buffer.surfaceElement

        ctx.setStrokeColor(RgbaColor(255, 160, 0, 255))
        ctx.lineWidth = 4f
        ctx.setLineDash(floatArrayOf(8f), 2f)
        expect(ctx.getLineDash().toList()).toEqual(listOf(8f, 8f))
        expect(ctx.lineDashOffset).toEqual(2f)

        ctx.beginPath()
        ctx.moveTo(10f, 30f)
        ctx.lineTo(130f, 30f)
        ctx.stroke()

        expect(el.getAttribute("data-last-op")).toEqual("strokePath")
        expect(el.getAttribute("data-line-dash")?.replace(".0", "")).toEqual("8,8")
        expect(el.getAttribute("data-line-dash-offset")?.substringBefore('.')).toEqual("2")

        // Pixel parity check: dash on near x=12, gap near x=22 (with offset=2, dash=[8,8] draws [0..6) and gaps [6..14))
        expect(buffer.getPixel(12, 30).r).toEqual(255)
        expect(buffer.getPixel(22, 30).a).toEqual(0)

        // Dashed strokeRect
        ctx.setLineDash(floatArrayOf(6f, 4f), 1f)
        ctx.strokeRect(20f, 45f, 40f, 20f)
        expect(el.getAttribute("data-last-op")).toEqual("strokeRect")
        expect(el.getAttribute("data-line-dash")?.replace(".0", "")).toEqual("6,4")
        expect(el.getAttribute("data-line-dash-offset")?.substringBefore('.')).toEqual("1")

        // Clear dash
        ctx.setLineDash(floatArrayOf(), 0f)
        ctx.strokeText("Dash", 10f, 18f)
        expect(el.getAttribute("data-last-op")).toEqual("strokeText")
        expect(el.getAttribute("data-line-dash")).toEqual("")
    }
}
