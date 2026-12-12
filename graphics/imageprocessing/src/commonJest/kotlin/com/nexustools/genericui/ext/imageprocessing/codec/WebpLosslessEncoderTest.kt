package com.nexustools.genericui.ext.imageprocessing.codec

import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webpLosslessEncoderSuite: JestSuiteNode = jestSuite("WebpLosslessEncoderTest") {

    fun assertRoundTripExact(src: ImageBuffer) {
        val encoded = WebpLosslessEncoder.encode(src)
        expect(encoded.size >= 25).toBe(true)
        expect(encoded.decodeToString(0, 4)).toBe("RIFF")
        expect(encoded.decodeToString(8, 12)).toBe("WEBP")
        expect(encoded.decodeToString(12, 16)).toBe("VP8L")
        expect(encoded[20].toInt() and 0xFF).toBe(0x2F)
        expect(ImageFormat.detectFromHeader(encoded)).toBe(ImageFormat.WEBP)

        val decoded = ImageLoader.loadFromBytes(encoded)
        expect(decoded.width).toBe(src.width)
        expect(decoded.height).toBe(src.height)
        for (y in 0 until src.height) {
            for (x in 0 until src.width) {
                expect(decoded.getPixel(x, y)).toEqual(src.getPixel(x, y))
            }
        }
    }

    it("round-trips solid opaque and solid transparent images pixel-for-pixel") {
        val solidRed = ImageBuffer(16, 12, PixelFormat.RGBA_8888).fill(RgbaColor(220, 38, 38, 255))
        assertRoundTripExact(solidRed)

        val solidSemi = ImageBuffer(9, 7, PixelFormat.RGBA_8888).fill(RgbaColor(12, 180, 240, 128))
        assertRoundTripExact(solidSemi)
    }

    it("round-trips full RGBA gradients and varying alpha channels pixel-for-pixel") {
        val w = 32
        val h = 24
        val grad = ImageBuffer(w, h, PixelFormat.RGBA_8888)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val r = (x * 255) / (w - 1)
                val g = (y * 255) / (h - 1)
                val b = ((x + y) * 255) / (w + h - 2)
                val a = if ((x + y) % 3 == 0) 255 else (x * 7 + y * 5) and 0xFF
                grad.setPixel(x, y, RgbaColor(r, g, b, a))
            }
        }
        assertRoundTripExact(grad)
    }

    it("round-trips odd-sized images including 1x1, 3x5, and 17x13 with RIFF even padding") {
        val oneByOne = ImageBuffer(1, 1, PixelFormat.RGBA_8888).apply {
            setPixel(0, 0, RgbaColor(42, 173, 251, 200))
        }
        assertRoundTripExact(oneByOne)

        val oddSmall = ImageBuffer(3, 5, PixelFormat.RGBA_8888)
        for (y in 0 until 5) {
            for (x in 0 until 3) {
                oddSmall.setPixel(x, y, RgbaColor((x * 80) and 0xFF, (y * 50) and 0xFF, (x * 33 + y * 41) and 0xFF, (100 + x * 40) and 0xFF))
            }
        }
        assertRoundTripExact(oddSmall)

        val oddLarge = ImageBuffer(17, 13, PixelFormat.RGBA_8888)
        for (y in 0 until 13) {
            for (x in 0 until 17) {
                oddLarge.setPixel(x, y, RgbaColor((x * 15) and 0xFF, (y * 19) and 0xFF, ((x xor y) * 17) and 0xFF, 255))
            }
        }
        assertRoundTripExact(oddLarge)
    }
}
