package com.nexustools.genericui.ext.canvas2d

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
fun canvas2DImageExportTest() = jestSuite("Canvas2D Image Export") {
    it("exports ImageBuffer and encoded PNG bytes offscreen") {
        val canvas = Canvas2D(width = 64, height = 48, doubleBuffer = true)
        val img = canvas.exportImage()
        expect(img.width).toBe(64)
        expect(img.height).toBe(48)
        val png = canvas.exportImageBytes(ImageEncodeOptions(format = ImageFormat.PNG))
        expect(png.size > 8).toBe(true)
        expect(png[0]).toBe(0x89.toByte())
        expect(png[1]).toBe(0x50.toByte())
        expect(png[2]).toBe(0x4E.toByte())
        expect(png[3]).toBe(0x47.toByte())
    }
}
