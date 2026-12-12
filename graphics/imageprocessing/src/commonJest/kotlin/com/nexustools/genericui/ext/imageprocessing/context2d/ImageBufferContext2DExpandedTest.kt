package com.nexustools.genericui.ext.imageprocessing.context2d

import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI
import kotlin.math.abs

@JestSuite
val imageBufferContext2DExpandedSuite: JestSuiteNode = jestSuite("ImageBufferContext2DExpandedTest") {

    it("ImageBufferMatrix2D performs affine ops, inversion, point transforms, and singular detection") {
        expect(ImageBufferMatrix2D.IDENTITY.isIdentity).toBe(true)
        val m = ImageBufferMatrix2D.IDENTITY
            .translate(10f, 20f)
            .scale(2f, 3f)
            .rotate((PI / 2.0).toFloat())
            .skewX(0.1f)
            .skewY(0.05f)
        expect(m.isIdentity).toBe(false)
        expect(m.maxScaleFactor() > 2f).toBe(true)

        val inv = m.invert()
        expect(inv).toBeNotNull()
        val (tx, ty) = m.transformPoint(4f, 5f)
        val (rx, ry) = inv!!.transformPoint(tx, ty)
        expect(abs(rx - 4f) < 1e-3f).toBe(true)
        expect(abs(ry - 5f) < 1e-3f).toBe(true)

        // Singular matrix (zero determinant) returns null on invert()
        val singular = ImageBufferMatrix2D(1f, 2f, 2f, 4f, 0f, 0f)
        expect(singular.invert()).toBeNull()
    }

    it("ImageBufferGradient2D supports linear, concentric/off-center radial, conic, and stop sorting") {
        val emptyGrad = ImageBufferGradient2D.linear(0f, 0f, 10f, 0f)
        expect(emptyGrad.sampleAt(5f, 0f)).toEqual(RgbaColor.TRANSPARENT)

        emptyGrad.addColorStop(0.5f, RgbaColor(0, 255, 0, 255))
        expect(emptyGrad.sampleAt(2f, 0f)).toEqual(RgbaColor(0, 255, 0, 255))

        // Unsorted insertion order
        val lin = ImageBufferGradient2D.linear(0f, 0f, 0f, 0f) // degenerate length -> t=0
            .addColorStop(1f, RgbaColor.BLUE)
            .addColorStop(0f, RgbaColor.RED)
        expect(lin.stopsCount).toEqual(2)
        expect(lin.stopOffsets.toList()).toEqual(listOf(0f, 1f))
        expect(lin.stopColors.size).toEqual(2)
        expect(lin.sampleAt(5f, 5f)).toEqual(RgbaColor.RED)

        // Concentric radial gradient
        val radConcentric = ImageBufferGradient2D.radial(50f, 50f, 10f, 50f, 50f, 30f)
            .addColorStop(0f, RgbaColor.WHITE)
            .addColorStop(1f, RgbaColor.BLACK)
        expect(radConcentric.sampleAt(50f, 50f)).toEqual(RgbaColor.WHITE)
        expect(radConcentric.sampleAt(90f, 50f)).toEqual(RgbaColor.BLACK)

        // Off-center radial gradient (both a != 0 and a == 0 branches)
        val radOff = ImageBufferGradient2D.radial(10f, 10f, 5f, 30f, 10f, 25f) // cdx=20, dr=20 => a=0
            .addColorStop(0f, RgbaColor.RED)
            .addColorStop(1f, RgbaColor.BLUE)
        val sOff = radOff.sampleAt(25f, 10f)
        expect(sOff.a).toEqual(255)

        val radOffNonZeroA = ImageBufferGradient2D.radial(10f, 10f, 2f, 30f, 10f, 10f)
            .addColorStop(0f, RgbaColor.RED)
            .addColorStop(1f, RgbaColor.BLUE)
        expect(radOffNonZeroA.sampleAt(35f, 10f).a).toEqual(255)
    }

    it("ImageBufferPattern2D handles all repetition modes, smoothing on/off, and transform") {
        val tile = com.nexustools.genericui.image.ImageBuffer(2, 2, PixelFormat.RGBA_8888)
        tile.setPixel(0, 0, RgbaColor(255, 0, 0, 255))
        tile.setPixel(1, 0, RgbaColor(0, 255, 0, 255))
        tile.setPixel(0, 1, RgbaColor(0, 0, 255, 255))
        tile.setPixel(1, 1, RgbaColor(255, 255, 255, 255))

        val rep = ImageBufferPattern2D(tile, ImageBufferPatternRepetition.REPEAT)
        expect(rep.sampleAt(-0.5f, -0.5f, smoothing = false)).toEqual(RgbaColor(255, 255, 255, 255))
        expect(rep.sampleAt(-1.5f, -1.5f, smoothing = false)).toEqual(RgbaColor(255, 0, 0, 255))
        expect(rep.sampleAt(0.5f, 0.5f, smoothing = true).a).toEqual(255)
        rep.setTransform(ImageBufferMatrix2D.IDENTITY.translate(1f, 0f))
        expect(rep.sampleAt(1.5f, 0.5f, smoothing = false)).toEqual(RgbaColor(255, 0, 0, 255))

        val repX = ImageBufferPattern2D(tile, ImageBufferPatternRepetition.REPEAT_X)
        expect(repX.sampleAt(5.5f, 0.5f, smoothing = false).a).toEqual(255)
        expect(repX.sampleAt(0.5f, 3.0f, smoothing = false)).toEqual(RgbaColor.TRANSPARENT)

        val repY = ImageBufferPattern2D(tile, ImageBufferPatternRepetition.REPEAT_Y)
        expect(repY.sampleAt(0.5f, 5.5f, smoothing = false).a).toEqual(255)
        expect(repY.sampleAt(3.0f, 0.5f, smoothing = false)).toEqual(RgbaColor.TRANSPARENT)

        val noRep = ImageBufferPattern2D(tile, ImageBufferPatternRepetition.NO_REPEAT)
        expect(noRep.sampleAt(0.2f, 0.2f, smoothing = false)).toEqual(RgbaColor(255, 0, 0, 255))
        expect(noRep.sampleAt(2.5f, 0.5f, smoothing = false)).toEqual(RgbaColor.TRANSPARENT)
    }

    it("ImageBufferPath2D parses SVG paths, curves, arcs, addPath, hit-testing, and EVENODD/NONZERO") {
        val svg = ImageBufferPath2D("M 0 0 L 40 0 V 40 H 0 Z m 10 10 l 20 0 q 5 10 0 20 c -5 5 -15 5 -20 0 z")
        expect(svg.isEmpty()).toBe(false)
        expect(svg.commandCount > 5).toBe(true)
        expect(svg.containsPoint(5f, 5f, ImageBufferFillRule.EVENODD)).toBe(true)
        expect(svg.containsPoint(5f, 5f, ImageBufferFillRule.NONZERO)).toBe(true)
        expect(svg.containsPoint(50f, 50f, ImageBufferFillRule.NONZERO)).toBe(false)

        val copy = ImageBufferPath2D(svg)
        expect(copy.commandCount).toEqual(svg.commandCount)

        val arcPath = ImageBufferPath2D()
        arcPath.moveTo(0f, 0f)
        arcPath.arcTo(50f, 0f, 50f, 50f, 15f)
        arcPath.ellipse(25f, 25f, 10f, 6f, 0.5f, 0f, PI.toFloat(), counterClockwise = true)
        expect(arcPath.containsStrokePoint(20f, 0f, 4f, ImageBufferLineCap.SQUARE)).toBe(true)
        expect(arcPath.containsStrokePoint(200f, 200f, 4f)).toBe(false)

        val added = ImageBufferPath2D()
        added.addPath(svg, ImageBufferMatrix2D.IDENTITY.translate(100f, 100f))
        expect(added.containsPoint(105f, 105f)).toBe(true)
    }

    it("DefaultCpuImageBuffer and DefaultCpuContext2DBackend cover clip masks, brush, floodFill, gradients, and pixel IO") {
        val buf = DefaultCpuImageBuffer(80, 80, doubleBuffer = true)
        val ctx = buf.getContext()

        // Nested clip masks: rect clip intersected with triangle polygon clip (EVENODD) and disjoint clip
        ctx.save()
        ctx.beginPath()
        ctx.rect(5f, 5f, 70f, 70f)
        ctx.clip()
        ctx.beginPath()
        ctx.moveTo(10f, 10f)
        ctx.lineTo(70f, 10f)
        ctx.lineTo(40f, 70f)
        ctx.closePath()
        ctx.clip(ImageBufferFillRule.EVENODD)
        ctx.setFillColor(RgbaColor(200, 30, 30, 255))
        ctx.fillRect(0f, 0f, 80f, 80f)
        // Inside triangle
        expect(buf.getPixel(40, 25).r).toEqual(200)
        // Outside triangle
        expect(buf.getPixel(10, 65).a).toEqual(0)

        // ClearRect under non-rect clip mask
        ctx.clearRect(35f, 20f, 10f, 10f)
        expect(buf.getPixel(40, 25).a).toEqual(0)

        // Disjoint nested clip leaves empty mask
        ctx.beginPath()
        ctx.rect(0f, 0f, 2f, 2f)
        ctx.clip()
        ctx.fillRect(0f, 0f, 80f, 80f)
        ctx.restore()

        // Brush stamp (paint and erase) + linear gradient + flood fill
        ctx.stampBrushStroke(10f, 10f, 30f, 10f, radius = 5f, hardness = 0.5f, color = RgbaColor(0, 255, 0, 255), opacity = 1f, erase = false)
        expect(buf.getPixel(20, 10).g > 200).toBe(true)
        ctx.stampBrushStroke(18f, 10f, 22f, 10f, radius = 4f, hardness = 0.8f, color = RgbaColor.BLACK, opacity = 1f, erase = true)
        expect(buf.getPixel(20, 10).a < 100).toBe(true)

        ctx.fillLinearGradient(0f, 50f, 40f, 50f, RgbaColor.RED, RgbaColor.BLUE, 0f, 50f, 40f, 20f)
        expect(buf.getPixel(2, 60).r > 200).toBe(true)
        expect(buf.getPixel(38, 60).b > 200).toBe(true)

        // Flood fill enclosed region
        ctx.clearRect(50f, 50f, 20f, 20f)
        ctx.floodFill(60, 60, RgbaColor(12, 34, 56, 255), tolerance = 0)
        expect(buf.getPixel(60, 60)).toEqual(RgbaColor(12, 34, 56, 255))

        // Subrect pixel IO, directRgba/Bgra, putImageData/getImageData, resize, reset
        val patch = ctx.createImageData(4, 4).apply { fill(RgbaColor(9, 8, 7, 255)) }
        ctx.putImageData(patch, 2, 2, 1, 1, 2, 2)
        val readSub = buf.readPixelsRgba(3, 3, 2, 2)
        expect(readSub[0]).toEqual(9.toByte())
        expect(buf.directBgraBytes()[((3 * 80 + 3) * 4)]).toEqual(7.toByte())
        expect(buf.directRgbaBytes().size).toEqual(80 * 80 * 4)

        val dashCopy = ctx.apply { setLineDash(floatArrayOf(4f, 2f, 1f), 1.5f) }.getLineDash()
        expect(dashCopy.size).toEqual(6)

        ctx.setGlobalCompositeOperation("multiply")
        expect(ctx.globalCompositeOperation).toEqual(ImageBufferCompositeOperation.MULTIPLY)

        buf.resize(32, 32)
        expect(buf.width).toEqual(32)
        ctx.reset()
        expect(ctx.getTransform().isIdentity).toBe(true)
        buf.dispose()
    }
}
