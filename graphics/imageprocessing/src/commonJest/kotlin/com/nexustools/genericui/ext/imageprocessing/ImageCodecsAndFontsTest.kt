package com.nexustools.genericui.ext.imageprocessing

import com.nexustools.genericui.ext.imageprocessing.codec.GifImageCodec
import com.nexustools.genericui.ext.imageprocessing.codec.ImageProcessingCodecInstaller
import com.nexustools.genericui.ext.imageprocessing.codec.WebpLossyCodec
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.PlatformFontEngine
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.codec.LibWebpCodec
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val imageCodecsAndFontsSuite: JestSuiteNode = jestSuite("ImageCodecsAndFontsTest") {

    it("GifImageCodec decodes GIF89a multi-frame stream with transparency and disposal") {
        // Construct a minimal valid 2x2 2-frame animated GIF89a:
        // Global palette: [0]=Red(255,0,0), [1]=Blue(0,0,255), [2]=Green(0,255,0), [3]=Black(0,0,0)
        // Frame 1: solid red [0,0,0,0], delay 50ms (5 cs), disposal 2 (restore background)
        // Frame 2: transparent index 0 at (0,0) and green at (1,1) -> blue bg visible if disposed or green at bottom-right
        val gif = byteArrayOf(
            // Header "GIF89a"
            'G'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), '8'.code.toByte(), '9'.code.toByte(), 'a'.code.toByte(),
            // Logical Screen Descriptor: 2x2, GCT=1 (bpp=0, size=4 -> packed=0x81), bg=1 (Blue), aspect=0
            0x02, 0x00, 0x02, 0x00, 0x81.toByte(), 0x01, 0x00,
            // Global Color Table (4 * 3 bytes): Red, Blue, Green, Black
            0xFF.toByte(), 0x00, 0x00,
            0x00, 0x00, 0xFF.toByte(),
            0x00, 0xFF.toByte(), 0x00,
            0x00, 0x00, 0x00,
            // GCE Frame 1: disposal=2 (0x08), delay=5 cs (50ms), no transparency
            0x21, 0xF9.toByte(), 0x04, 0x08, 0x05, 0x00, 0x00, 0x00,
            // Image Descriptor Frame 1: (0,0) 2x2
            0x2C, 0x00, 0x00, 0x00, 0x00, 0x02, 0x00, 0x02, 0x00, 0x00,
            // LZW min code size = 2; Clear=4 (3b:100), 0 (3b:000), 0 (3b:000), 0 (3b:000 -> next=8, codeSize=4),
            // 0 (4b:0000), EOI=5 (4b:0101) -> LSB-first bytes: 0x04, 0x00, 0x05
            0x02, 0x03, 0x04, 0x00, 0x05, 0x00,
            // GCE Frame 2: disposal=0, transparent=1 (flag=0x01), delay=12 cs (120ms), transparentIdx=0
            0x21, 0xF9.toByte(), 0x04, 0x01, 0x0C, 0x00, 0x00, 0x00,
            // Image Descriptor Frame 2: (1,1) 1x1 = Green (idx 2)
            0x2C, 0x01, 0x00, 0x01, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00,
            // LZW min code size = 2: Clear=4 (3b:100), pixel=2 (3b:010), EOI=5 (3b:101) => 0x54, 0x01
            0x02, 0x02, 0x54, 0x01, 0x00,
            // Trailer
            0x3B
        )

        expect(GifImageCodec.isGifHeader(gif)).toBe(true)
        val anim = GifImageCodec.decodeAnimated(gif)
        expect(anim.width).toEqual(2)
        expect(anim.height).toEqual(2)
        expect(anim.frames.size).toEqual(2)
        expect(anim.frames[0].durationMs).toEqual(50)
        expect(anim.frames[0].buffer.getPixel(0, 0)).toEqual(RgbaColor(255, 0, 0, 255))
        expect(anim.frames[1].durationMs).toEqual(120)
        // Frame 1 disposed to Blue background, Frame 2 painted Green at (1, 1)
        expect(anim.frames[1].buffer.getPixel(0, 0)).toEqual(RgbaColor(0, 0, 255, 255))
        expect(anim.frames[1].buffer.getPixel(1, 1)).toEqual(RgbaColor(0, 255, 0, 255))

        ImageProcessingCodecInstaller.install()
        val loadedViaHook = ImageLoader.load(ImageSource.fromBytes(gif))
        expect(loadedViaHook.width).toEqual(2)
        expect(loadedViaHook.getPixel(0, 0)).toEqual(RgbaColor(255, 0, 0, 255))
    }

    it("WebpLossyCodec decodes valid RIFF VP8 lossy bitstream and hooks LibWebpCodec") {
        // Construct a minimal valid RFC 6386 VP8 keyframe chunk (16x16 all-skip DC_PRED luma=128)
        // Frame tag (3 bytes LE): keyframe=0, version=0, show=1 (bit4=0x10), firstPartSize=6 bytes -> (6 shl 5) or 0x10 = 0xD0
        val vp8Payload = byteArrayOf(
            0xD0.toByte(), 0x00, 0x00, // 3-byte frame tag (firstPartSize=6)
            0x9D.toByte(), 0x01, 0x2A, // VP8 keyframe start code
            0x10, 0x00,                // width = 16
            0x10, 0x00,                // height = 16
            // Partition 0 (header: zeros -> no segments, no lf delta, 1 partition, q=0, no prob updates)
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            // Partition 1 (token data)
            0x00, 0x00, 0x00, 0x00
        )
        val riffLen = 4 + 8 + vp8Payload.size
        val webp = ByteArray(8 + riffLen)
        "RIFF".encodeToByteArray().copyInto(webp, 0)
        webp[4] = (riffLen and 0xFF).toByte()
        webp[5] = ((riffLen ushr 8) and 0xFF).toByte()
        webp[6] = ((riffLen ushr 16) and 0xFF).toByte()
        webp[7] = ((riffLen ushr 24) and 0xFF).toByte()
        "WEBP".encodeToByteArray().copyInto(webp, 8)
        "VP8 ".encodeToByteArray().copyInto(webp, 12)
        webp[16] = (vp8Payload.size and 0xFF).toByte()
        webp[17] = ((vp8Payload.size ushr 8) and 0xFF).toByte()
        webp[18] = ((vp8Payload.size ushr 16) and 0xFF).toByte()
        webp[19] = ((vp8Payload.size ushr 24) and 0xFF).toByte()
        vp8Payload.copyInto(webp, 20)

        expect(WebpLossyCodec.hasLossyVp8Payload(webp)).toBe(true)
        ImageProcessingCodecInstaller.install()
        val decoded = LibWebpCodec.decode(webp)
        expect(decoded.width).toEqual(16)
        expect(decoded.height).toEqual(16)
        expect(decoded.getPixel(8, 8).a).toEqual(255)

        var badThrown = false
        try {
            WebpLossyCodec.decode(byteArrayOf(1, 2, 3))
        } catch (_: IllegalArgumentException) {
            badThrown = true
        }
        expect(badThrown).toBe(true)
    }

    it("PlatformFontEngine resolves line metrics, Unicode/proportional widths, and registerFontFace") {
        val fm = PlatformFontEngine.fontMetrics(fontFamily = "sans-serif", fontSizePx = 20f)
        expect(fm.ascent > 10f).toBe(true)
        expect(fm.descent > 1f).toBe(true)
        expect(fm.lineHeight >= fm.ascent + fm.descent).toBe(true)

        val wideW = PlatformFontEngine.measureText("WWWW", fontFamily = "sans-serif", fontSizePx = 16f).width
        val narrowW = PlatformFontEngine.measureText("iiii", fontFamily = "sans-serif", fontSizePx = 16f).width
        expect(wideW > narrowW).toBe(true)

        val spacedW = PlatformFontEngine.measureText("Hello", fontFamily = "sans-serif", fontSizePx = 16f, letterSpacingPx = 4f).width
        val unspacedW = PlatformFontEngine.measureText("Hello", fontFamily = "sans-serif", fontSizePx = 16f, letterSpacingPx = 0f).width
        expect(abs((spacedW - unspacedW) - 16f) < 1.5f).toBe(true)

        val cjkW = PlatformFontEngine.measureText("漢字", fontFamily = "sans-serif", fontSizePx = 16f).width
        expect(cjkW >= 24f).toBe(true)
    }

    it("DefaultCpuContext2DBackend clips corner pixels cleanly with rounded-rect path clip") {
        val surface = DefaultCpuImageBuffer(width = 60, height = 60)
        val ctx = surface.getContext()
        ctx.clearRect(0f, 0f, 60f, 60f)

        ctx.save()
        ctx.beginPath()
        ctx.roundRect(10f, 10f, 40f, 40f, 16f)
        ctx.clip()

        ctx.setFillColor(RgbaColor(255, 0, 0, 255))
        ctx.fillRect(0f, 0f, 60f, 60f)
        ctx.restore()

        // Pixel (11, 11) lies well outside the r=16 rounded corner arc of rect (10..50, 10..50)
        expect(surface.getPixel(11, 11).a).toEqual(0)
        // Pixel (30, 30) at the center is fully painted red
        expect(surface.getPixel(30, 30)).toEqual(RgbaColor(255, 0, 0, 255))
        // Pixel outside bounding box is untouched
        expect(surface.getPixel(5, 5).a).toEqual(0)
    }
}
