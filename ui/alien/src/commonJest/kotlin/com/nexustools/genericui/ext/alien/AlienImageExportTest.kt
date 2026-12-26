package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
fun alienImageExportTest() = jestSuite("Alien Image Export") {
    it("exports canvas image and encoded bytes via IAlien") {
        val container = AlienContainer()
        val canvasImg = container.exportCanvasImage(0f)
        expect(canvasImg.width > 0).toBe(true)
        expect(canvasImg.height > 0).toBe(true)
    }

    it("encodes exported image bytes as PNG") {
        val container = AlienContainer()
        val bytes = container.exportImageBytes(ImageEncodeOptions(format = ImageFormat.PNG))
        expect(bytes.size > 8).toBe(true)
        expect(bytes[0]).toBe(0x89.toByte())
        expect(bytes[1]).toBe(0x50.toByte())
    }
}
