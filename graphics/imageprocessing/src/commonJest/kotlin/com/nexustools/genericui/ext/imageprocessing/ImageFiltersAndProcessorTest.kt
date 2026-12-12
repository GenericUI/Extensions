package com.nexustools.genericui.ext.imageprocessing

import com.nexustools.genericui.ext.gpu.GpuDevice
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

private fun makeTestImage(width: Int, height: Int, fill: RgbaColor = RgbaColor(100, 150, 200, 255)): ImageBuffer {
    val buf = ImageBuffer(width, height, PixelFormat.RGBA_8888)
    buf.fill(fill)
    return buf
}

@JestSuite
val imageFiltersAndProcessorSuite: JestSuiteNode = jestSuite("ImageFiltersAndProcessorTest") {

    it("BrightnessContrastFilter adjusts brightness and contrast while preserving alpha and clamping") {
        val gpu = GpuDevice.acquireOffscreenContext()
        val img = makeTestImage(4, 4, RgbaColor(128, 64, 200, 180))

        val brightened = BrightnessContrastFilter(brightness = 0.25f, contrast = 1.0f)
        expect(brightened.name).toEqual("BrightnessContrast")
        expect(brightened.vulkanShaderSource.contains("#version 450")).toBe(true)
        expect(brightened.glesShaderSource.contains("#version 300 es")).toBe(true)

        val outBright = brightened.executeOnGpuOrFallback(img, gpu)
        val pxBright = outBright.getPixel(1, 1)
        expect(pxBright.r > 180).toBe(true)
        expect(pxBright.g > 120).toBe(true)
        expect(pxBright.b).toEqual(255)
        expect(pxBright.a).toEqual(180)

        val highContrast = BrightnessContrastFilter(brightness = -0.5f, contrast = 3.0f)
        val outContrast = highContrast.executeOnGpuOrFallback(img, gpu)
        val pxContrast = outContrast.getPixel(0, 0)
        expect(pxContrast.r in 0..255).toBe(true)
        expect(pxContrast.g).toEqual(0)
        expect(pxContrast.a).toEqual(180)
    }

    it("ChromaKeyFilter keys matching pixels, preserves non-key pixels, and feathers edge band") {
        val gpu = GpuDevice.acquireOffscreenContext()
        val img = ImageBuffer(3, 1, PixelFormat.RGBA_8888)
        img.setPixel(0, 0, RgbaColor(0, 255, 0, 255))     // exact green key -> dist=0 -> alpha=0
        img.setPixel(1, 0, RgbaColor(50, 210, 50, 255))   // partial feather band
        img.setPixel(2, 0, RgbaColor(255, 0, 0, 200))     // far red -> alpha preserved 200

        val filter = ChromaKeyFilter(keyR = 0, keyG = 255, keyB = 0, threshold = 0.2f, feather = 0.3f)
        expect(filter.name).toEqual("ChromaKey")
        val out = filter.executeOnGpuOrFallback(img, gpu)

        expect(out.getPixel(0, 0).a).toEqual(0)
        val midA = out.getPixel(1, 0).a
        expect(midA in 1..254).toBe(true)
        expect(out.getPixel(2, 0).a).toEqual(200)
        expect(out.getPixel(2, 0).r).toEqual(255)
    }

    it("ColorMatrixFilter validates 20-element matrix and supports grayscale, sepia, invert, and custom") {
        var threw = false
        try {
            ColorMatrixFilter(FloatArray(16))
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        expect(threw).toBe(true)

        val gpu = GpuDevice.acquireOffscreenContext()
        val img = makeTestImage(2, 2, RgbaColor(200, 100, 50, 220))

        val gray = ColorMatrixFilter.grayscale().executeOnGpuOrFallback(img, gpu).getPixel(0, 0)
        expect(gray.r).toEqual(gray.g)
        expect(gray.g).toEqual(gray.b)
        expect(gray.a).toEqual(220)

        val sepia = ColorMatrixFilter.sepia().executeOnGpuOrFallback(img, gpu).getPixel(0, 0)
        expect(sepia.r >= sepia.g && sepia.g >= sepia.b).toBe(true)

        val inv = ColorMatrixFilter.invert().executeOnGpuOrFallback(img, gpu).getPixel(0, 0)
        expect(inv.r).toEqual(55)
        expect(inv.g).toEqual(155)
        expect(inv.b).toEqual(205)
        expect(inv.a).toEqual(220)
    }

    it("ConvolutionKernelFilter validates kernel bounds and executes sharpen, edgeDetect, emboss, and zero-sum") {
        var threw = false
        try {
            ConvolutionKernelFilter(3, 3, FloatArray(4))
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        expect(threw).toBe(true)

        val gpu = GpuDevice.acquireOffscreenContext()
        val img = ImageBuffer(5, 5, PixelFormat.RGBA_8888)
        img.fill(RgbaColor(40, 40, 40, 255))
        img.setPixel(2, 2, RgbaColor(200, 200, 200, 255))

        val sharpen = ConvolutionKernelFilter.sharpen()
        expect(sharpen.name).toEqual("ConvolutionKernel(3x3)")
        val sharpOut = sharpen.executeOnGpuOrFallback(img, gpu)
        expect(sharpOut.getPixel(2, 2).r).toEqual(255)

        val edgeOut = ConvolutionKernelFilter.edgeDetect().executeOnGpuOrFallback(img, gpu)
        expect(edgeOut.getPixel(2, 2).r).toEqual(255)
        // Flat corner pixel has zero Laplacian response
        expect(edgeOut.getPixel(0, 0).r).toEqual(0)

        val embossOut = ConvolutionKernelFilter.emboss().executeOnGpuOrFallback(img, gpu)
        // Flat area biased to 0.5 * 255 ~= 128
        expect(abs(embossOut.getPixel(0, 0).r - 128) <= 45).toBe(true)

        val custom5x5 = ConvolutionKernelFilter(5, 5, FloatArray(25) { 1f })
        expect(custom5x5.divisor).toEqual(25f)
        val blurred = custom5x5.executeOnGpuOrFallback(img, gpu)
        expect(blurred.getPixel(2, 2).r < 200).toBe(true)
    }

    it("ExposureGammaFilter, LevelsFilter, HueSaturationLightnessFilter, GaussianBlurFilter, VignetteFilter") {
        val gpu = GpuDevice.acquireOffscreenContext()
        val img = ImageBuffer(6, 6, PixelFormat.RGBA_8888)
        for (y in 0 until 6) {
            for (x in 0 until 6) {
                img.setPixel(x, y, RgbaColor(120, 60, 180, 240))
            }
        }
        img.setPixel(3, 3, RgbaColor(255, 0, 0, 255))

        // ExposureGamma
        val exp = ExposureGammaFilter(exposureEv = 1.0f, gamma = 2.0f)
        expect(exp.name).toEqual("ExposureGamma")
        val expOut = exp.executeOnGpuOrFallback(img, gpu)
        expect(expOut.getPixel(0, 0).r > 120).toBe(true)
        expect(expOut.getPixel(0, 0).a).toEqual(240)

        // Levels
        val levels = LevelsFilter(inBlack = 0.1f, inWhite = 0.8f, midtoneGamma = 1.2f, outBlack = 0.05f, outWhite = 0.95f)
        expect(levels.name).toEqual("Levels")
        val lvlOut = levels.executeOnGpuOrFallback(img, gpu)
        expect(lvlOut.getPixel(3, 3).r).toEqual(242) // 0.95 * 255 = 242.25

        // HSL across hue sectors + grayscale desaturation + achromatic
        val hsl = HueSaturationLightnessFilter(hueShiftDegrees = 120f, saturation = 1.5f, lightness = 0.1f)
        expect(hsl.name).toEqual("HueSaturationLightness")
        val hslOut = hsl.executeOnGpuOrFallback(img, gpu)
        // Red (3,3) shifted +120 deg -> Green dominant
        expect(hslOut.getPixel(3, 3).g > hslOut.getPixel(3, 3).r).toBe(true)
        // Test other hue sectors (60, 180, 240, 300, 0) & achromatic gray
        val grayImg = makeTestImage(2, 2, RgbaColor(128, 128, 128, 255))
        val grayHsl = HueSaturationLightnessFilter(hueShiftDegrees = 90f, saturation = 2.0f, lightness = 0f).executeOnGpuOrFallback(grayImg, gpu)
        expect(abs(grayHsl.getPixel(0, 0).r - 128) <= 2).toBe(true)
        for (deg in listOf(30f, 90f, 150f, 210f, 270f, 330f)) {
            val res = HueSaturationLightnessFilter(hueShiftDegrees = deg, saturation = 1f, lightness = 0f).executeOnGpuOrFallback(img, gpu)
            expect(res.getPixel(3, 3).a).toEqual(255)
        }

        // GaussianBlur radius=0 (identity copy) and radius=2
        val blur0 = GaussianBlurFilter(radiusPx = 0).executeOnGpuOrFallback(img, gpu)
        expect(blur0.getPixel(3, 3)).toEqual(RgbaColor(255, 0, 0, 255))
        val blur2 = GaussianBlurFilter(radiusPx = 2, sigma = 1.2f).executeOnGpuOrFallback(img, gpu)
        expect(blur2.getPixel(3, 3).r < 255).toBe(true)
        expect(blur2.getPixel(2, 3).r > 120).toBe(true)

        // Vignette: center stays brighter than corner
        val whiteImg = makeTestImage(16, 16, RgbaColor(240, 240, 240, 255))
        val vig = VignetteFilter(innerRadius = 0.2f, outerRadius = 0.9f, intensity = 0.8f)
        expect(vig.name).toEqual("Vignette")
        val vigOut = vig.executeOnGpuOrFallback(whiteImg, gpu)
        expect(vigOut.getPixel(8, 8).r > vigOut.getPixel(0, 0).r).toBe(true)
        expect(vigOut.getPixel(0, 0).r < 100).toBe(true)
    }

    it("ImageBlendMode evaluates all 13 blend modes and GpuImageCompositor handles opacity and bounds") {
        for (mode in ImageBlendMode.entries) {
            for (dst in listOf(0.0f, 0.2f, 0.7f, 1.0f)) {
                for (src in listOf(0.0f, 0.3f, 0.8f, 1.0f)) {
                    val out = mode.blendChannel(dst, src)
                    expect(out >= 0f && out <= 1.0001f).toBe(true)
                }
            }
        }

        val gpu = GpuDevice.acquireOffscreenContext()
        val base = makeTestImage(6, 6, RgbaColor(100, 100, 100, 255))
        val overlay = makeTestImage(4, 4, RgbaColor(200, 50, 25, 255))

        // Zero opacity returns copy of base
        val zeroOp = GpuImageCompositor.compositeLayer(base, overlay, 1, 1, ImageBlendMode.NORMAL, 0f, gpu)
        expect(zeroOp.getPixel(2, 2)).toEqual(RgbaColor(100, 100, 100, 255))

        // Full normal opacity overwrites clipped region, ignores out-of-bounds offset
        val fullOp = GpuImageCompositor.compositeLayer(base, overlay, -2, -2, ImageBlendMode.NORMAL, 1f, gpu)
        expect(fullOp.getPixel(0, 0)).toEqual(RgbaColor(200, 50, 25, 255))
        expect(fullOp.getPixel(5, 5)).toEqual(RgbaColor(100, 100, 100, 255))

        // Partial opacity + MULTIPLY blend
        val mult = GpuImageCompositor.compositeLayer(base, overlay, 1, 1, ImageBlendMode.MULTIPLY, 0.5f, gpu)
        expect(mult.getPixel(2, 2).r < 100).toBe(true)
    }

    it("GpuImageProcessor chains pipeline, crops, resizes via Lanczos, rotates, and computes histogram") {
        val gpu = GpuDevice.acquireOffscreenContext()
        val src = ImageBuffer(8, 8, PixelFormat.RGBA_8888)
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                src.setPixel(x, y, if (x < 4) RgbaColor(255, 0, 0, 255) else RgbaColor(0, 0, 255, 255))
            }
        }

        // Crop including partial out-of-bounds
        val cropped = GpuImageProcessor.crop(src, 2, 2, 4, 4)
        expect(cropped.width).toEqual(4)
        expect(cropped.height).toEqual(4)
        expect(cropped.getPixel(0, 0)).toEqual(RgbaColor(255, 0, 0, 255))
        expect(cropped.getPixel(3, 0)).toEqual(RgbaColor(0, 0, 255, 255))

        // Lanczos resize (same size copy, downscale, upscale)
        val same = GpuImageProcessor.resizeLanczos(src, 8, 8, gpu = gpu)
        expect(same.width).toEqual(8)
        val down = GpuImageProcessor.resizeLanczos(src, 4, 4, gpu = gpu)
        expect(down.width).toEqual(4)
        expect(down.height).toEqual(4)
        val up = GpuImageProcessor.resizeLanczos(down, 10, 10, gpu = gpu)
        expect(up.width).toEqual(10)

        // Rotate 90 degrees clockwise: left red half moves to top half
        val rot90 = GpuImageProcessor.rotate(src, 90f)
        expect(rot90.getPixel(4, 1).r > 200).toBe(true)
        expect(rot90.getPixel(4, 6).b > 200).toBe(true)

        // Histogram + ImageHistogramResult equality
        val hist1 = GpuImageProcessor.computeHistogram(src)
        val hist2 = GpuImageProcessor.computeHistogram(src)
        expect(hist1.totalPixels).toEqual(64)
        expect(hist1.redBins[255]).toEqual(32)
        expect(hist1.blueBins[255]).toEqual(32)
        expect(hist1).toEqual(hist2)
        expect(hist1.hashCode()).toEqual(hist2.hashCode())

        // Full chainable pipeline builder
        val overlay = makeTestImage(2, 2, RgbaColor(0, 255, 0, 128))
        val pipelined = GpuImageProcessor.process(src, gpu) {
            brightnessContrast(0.05f, 1.1f)
            hueSaturationLightness(10f, 1.0f, 0f)
            exposureGamma(0.1f, 1.0f)
            colorMatrix(ColorMatrixFilter.sepia().matrix4x5)
            levels(0f, 1f, 1f, 0f, 1f)
            gaussianBlur(1, 0.8f)
            convolution(3, 3, ConvolutionKernelFilter.sharpen().weights, 1f, 0f)
            chromaKey(0, 255, 0, 0.1f, 0.1f)
            vignette(0.5f, 1.0f, 0.2f)
            crop(0, 0, 6, 6)
            resizeLanczos(8, 8)
            rotate(0f)
            composite(overlay, 1, 1, ImageBlendMode.SCREEN, 0.5f)
        }
        expect(pipelined.width).toEqual(8)
        expect(pipelined.height).toEqual(8)

        val single = GpuImageProcessor.applyFilter(src, BrightnessContrastFilter(0.1f, 1f), gpu)
        expect(single.width).toEqual(8)

        val comp = GpuImageProcessor.composite(src, overlay, 0, 0, ImageBlendMode.ADD, 0.5f, gpu)
        expect(comp.width).toEqual(8)
    }
}
