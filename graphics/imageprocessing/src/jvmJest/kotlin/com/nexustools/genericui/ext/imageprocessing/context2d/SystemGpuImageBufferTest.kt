package com.nexustools.genericui.ext.imageprocessing.context2d

import com.nexustools.genericui.ext.gpu.GpuDevice
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val systemGpuImageBufferSuite: JestSuiteNode = jestSuite("SystemGpuImageBufferTest") {

    it("GpuContext2DShaderCatalog provides Vulkan 450 and GLES 300 sources for all 12 keys") {
        val keys = GpuContext2DShaderCatalog.allProgramKeys()
        expect(keys.size).toEqual(12)
        for (key in keys) {
            expect(GpuContext2DShaderCatalog.vulkanSourceForKey(key).contains("#version 450")).toBe(true)
            expect(GpuContext2DShaderCatalog.glesSourceForKey(key).contains("#version 300 es")).toBe(true)
        }
        // Fallback key path
        expect(GpuContext2DShaderCatalog.vulkanSourceForKey("unknown_key").contains("#version 450")).toBe(true)
        expect(GpuContext2DShaderCatalog.glesSourceForKey("unknown_key").contains("#version 300 es")).toBe(true)
    }

    it("SystemGpuImageBuffer supports unbuffered and double-buffered modes, dirty rects, pixel IO, and resize") {
        val gpu = GpuDevice.acquireOffscreenContext(preferVulkan = true)
        val doubleBuf = SystemGpuImageBuffer(width = 40, height = 30, doubleBuffer = true, gpuContext = gpu)
        var dirtyCalls = 0
        doubleBuf.addDirtyListener { _, _, _, _, _ -> dirtyCalls++ }

        doubleBuf.setPixel(5, 6, RgbaColor(10, 20, 30, 255))
        expect(doubleBuf.getPixel(5, 6)).toEqual(RgbaColor(10, 20, 30, 255))
        expect(doubleBuf.getPixel(-1, 0)).toEqual(RgbaColor.TRANSPARENT)
        expect(dirtyCalls > 0).toBe(true)

        // Flush partial dirty rect copies to frontBytes & bgraBufferBytes
        doubleBuf.flush()
        expect(doubleBuf.flushCount).toEqual(1L)
        expect(doubleBuf.directRgbaBytes()[(6 * 40 + 5) * 4]).toEqual(10.toByte())
        expect(doubleBuf.directBgraBytes()[(6 * 40 + 5) * 4]).toEqual(30.toByte())

        // Subrect writePixelsRgba + readPixelsRgba with clipping
        val patch = ByteArray(4 * 4 * 4) { i -> if (i % 4 == 3) (-1).toByte() else 77 }
        doubleBuf.writePixelsRgba(patch, 4, 4, dx = -1, dy = -1)
        val readSub = doubleBuf.readPixelsRgba(0, 0, 2, 2)
        expect(readSub[0]).toEqual(77.toByte())
        expect(readSub[3]).toEqual((-1).toByte())

        // Resize reallocates front/back/gpuTexture
        doubleBuf.resize(24, 24)
        expect(doubleBuf.width).toEqual(24)
        expect(doubleBuf.height).toEqual(24)
        doubleBuf.fill(RgbaColor.TRANSPARENT)
        doubleBuf.flush()
        doubleBuf.dispose()

        // Unbuffered direct mode (bytes === activeDrawBytes)
        val directBuf = SystemGpuImageBuffer(width = 20, height = 20, doubleBuffer = false, gpuContext = gpu)
        expect(directBuf.activeDrawBytes === directBuf.bytes).toBe(true)
        directBuf.setPixel(2, 3, RgbaColor(200, 100, 50, 255))
        expect(directBuf.directRgbaBytes()[(3 * 20 + 2) * 4]).toEqual(200.toByte())
        directBuf.dispose()
    }

    it("GpuAcceleratedContext2DBackend executes paths, roundRect SDF, clips, text, drawImage, brush, gradient, and floodFill") {
        val surface = SystemGpuImageBuffer(width = 100, height = 100, doubleBuffer = true)
        val ctx = surface.getContext()

        // 1. State stack & transforms
        ctx.save()
        ctx.translate(10f, 10f)
        ctx.scale(2f, 2f)
        ctx.rotate(0f)
        ctx.transform(1f, 0f, 0f, 1f, 1f, 2f)
        expect(ctx.getTransform().isIdentity).toBe(false)
        ctx.setTransform(1f, 0f, 0f, 1f, 0f, 0f)
        ctx.resetTransform()
        ctx.restore()

        // 2. fillRect fast path + alpha blend path + strokeRect
        ctx.setFillColor(RgbaColor(255, 0, 0, 255))
        ctx.fillRect(0f, 0f, 20f, 20f)
        expect(surface.getPixel(5, 5)).toEqual(RgbaColor(255, 0, 0, 255))

        ctx.setGlobalAlpha(0.5f)
        ctx.setFillColor(RgbaColor(0, 0, 255, 255))
        ctx.fillRect(0f, 0f, 20f, 20f)
        expect(surface.getPixel(5, 5).b > 100).toBe(true)
        ctx.setGlobalAlpha(1f)

        ctx.setStrokeColor(RgbaColor(0, 255, 0, 255))
        ctx.lineWidth = 3f
        ctx.strokeRect(25f, 5f, 20f, 20f)
        expect(surface.getPixel(25, 15).g > 200).toBe(true)

        // 3. roundRect analytical SDF fill + clip
        ctx.save()
        ctx.beginPath()
        ctx.roundRect(10f, 30f, 50f, 40f, 12f)
        ctx.clip()
        ctx.setFillColor(RgbaColor(20, 220, 40, 255))
        ctx.fillRect(0f, 0f, 100f, 100f)
        expect(surface.getPixel(35, 50)).toEqual(RgbaColor(20, 220, 40, 255))
        expect(surface.getPixel(10, 30).a).toEqual(0) // outside rounded corner
        ctx.clearRect(30f, 45f, 10f, 10f)
        expect(surface.getPixel(35, 50).a).toEqual(0)
        ctx.restore()

        // 4. Polygon fill (EVENODD vs NONZERO) & stroke & hit tests
        val star = ImageBufferPath2D().apply {
            moveTo(60f, 10f)
            lineTo(90f, 10f)
            lineTo(90f, 40f)
            lineTo(60f, 40f)
            closePath()
            moveTo(70f, 20f)
            lineTo(70f, 30f)
            lineTo(80f, 30f)
            lineTo(80f, 20f)
            closePath()
        }
        expect(ctx.isPointInPath(star, 75f, 25f, ImageBufferFillRule.EVENODD)).toBe(false)
        expect(ctx.isPointInStroke(star, 60f, 25f)).toBe(true)
        ctx.setFillColor(RgbaColor(180, 90, 240, 255))
        ctx.fill(star, ImageBufferFillRule.EVENODD)
        expect(surface.getPixel(65, 15).b).toEqual(240)
        ctx.stroke(star)

        // 5. Text, drawImage, imageData, brush, gradient, floodFill
        ctx.setFillColor(RgbaColor.WHITE)
        ctx.fillText("GPU", 10f, 90f)
        expect(ctx.measureText("GPU").width > 0f).toBe(true)

        val sprite = com.nexustools.genericui.image.ImageBuffer(4, 4, PixelFormat.RGBA_8888).apply {
            fill(RgbaColor(255, 128, 0, 255))
        }
        ctx.drawImage(sprite, 80f, 80f)
        expect(surface.getPixel(82, 82)).toEqual(RgbaColor(255, 128, 0, 255))

        val imgData = ctx.getImageData(80, 80, 4, 4)
        ctx.putImageData(imgData, 85, 80, 0, 0, 2, 2)
        expect(surface.getPixel(85, 80)).toEqual(RgbaColor(255, 128, 0, 255))

        ctx.stampBrushStroke(5f, 80f, 15f, 80f, 4f, 0.5f, RgbaColor(0, 255, 255, 255), 1f, erase = false)
        expect(surface.getPixel(10, 80).b > 150).toBe(true)
        ctx.stampBrushStroke(10f, 80f, 10f, 80f, 4f, 0.5f, RgbaColor.BLACK, 1f, erase = true)

        ctx.fillLinearGradient(0f, 90f, 20f, 90f, RgbaColor.RED, RgbaColor.BLUE, 0f, 90f, 20f, 10f)
        expect(surface.getPixel(1, 95).r > 200).toBe(true)

        ctx.clearRect(50f, 70f, 12f, 12f)
        ctx.floodFill(55, 75, RgbaColor(44, 55, 66, 255), 0)
        expect(surface.getPixel(55, 75)).toEqual(RgbaColor(44, 55, 66, 255))

        val beforeSwap = surface.flushCount
        ctx.swapBuffers()
        expect(surface.flushCount).toEqual(beforeSwap + 1L)
        expect(surface.flushCount).toEqual(2L)
        ctx.reset()
        expect(surface.getPixel(82, 82).a).toEqual(0)
        surface.dispose()
    }
}
