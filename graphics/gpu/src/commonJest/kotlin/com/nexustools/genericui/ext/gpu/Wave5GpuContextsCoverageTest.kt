package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.GLBufferTarget
import com.nexustools.genericui.component.media.GLBufferUsage
import com.nexustools.genericui.component.media.GLCapability
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.component.media.GLDataType
import com.nexustools.genericui.component.media.GLPrimitive
import com.nexustools.genericui.component.media.GLReadFormat
import com.nexustools.genericui.component.media.GLTextureFilter
import com.nexustools.genericui.component.media.GLTextureFormat
import com.nexustools.genericui.component.media.GLTextureParameters
import com.nexustools.genericui.component.media.GLTextureTarget
import com.nexustools.genericui.component.media.GLTextureWrap
import com.nexustools.genericui.component.media.GLVertexAttribLayout
import com.nexustools.genericui.desktop.canvas.DesktopGLContextImpl
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave5GpuContextsCoverageSuite: JestSuiteNode = jestSuite("Wave5GpuContextsCoverageTest") {

    it("covers DesktopGLContextImpl gl_VertexID draw, packed vec4 pos+uv attrib, mipmap sampling, and null program draw", timeoutMs = 10_000L) {
        val gl = DesktopGLContextImpl(initialWidth = 32, initialHeight = 32)
        gl.viewport(0, 0, 32, 32)
        gl.clearColor(0f, 0f, 0f, 1f)
        gl.clear(setOf(GLClearBuffer.COLOR))

        // 1. Draw with program == null and NO vertex attribute buffers (hits gl_VertexID fullscreen quad)
        gl.useProgram(null)
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 6)

        // 2. Create 16x16 texture with mipmaps + LINEAR_MIPMAP_LINEAR and draw into a tiny 2x2 viewport to trigger lod > 0
        val tex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        val texPixels = ByteArray(16 * 16 * 4) { idx ->
            when (idx % 4) {
                0 -> 200.toByte()
                1 -> 100.toByte()
                2 -> 50.toByte()
                else -> 255.toByte()
            }
        }
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 16, 16, texPixels)
        gl.generateMipmap(GLTextureTarget.TEXTURE_2D)
        gl.texParameters(
            GLTextureTarget.TEXTURE_2D,
            GLTextureParameters(
                minFilter = GLTextureFilter.LINEAR_MIPMAP_LINEAR,
                magFilter = GLTextureFilter.NEAREST,
                wrapS = GLTextureWrap.MIRRORED_REPEAT,
                wrapT = GLTextureWrap.CLAMP_TO_EDGE
            )
        )

        val vs = gl.createShader(
            ShaderType.VERTEX,
            "attribute vec4 aPosUv; varying vec2 vUv; void main() { vUv = aPosUv.zw; gl_Position = vec4(aPosUv.xy, 0.0, 1.0); }"
        )
        val fs = gl.createShader(
            ShaderType.FRAGMENT,
            "precision mediump float; uniform sampler2D uTex; uniform float uGamma; varying vec2 vUv; void main() { gl_FragColor = texture2D(uTex, vUv) * uGamma; }"
        )
        val prog = gl.createProgram(vs, fs)
        gl.useProgram(prog)
        gl.uniform1f(gl.getUniformLocation(prog, "uGamma")!!, 1.0f)

        val vbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
        gl.bufferData(
            GLBufferTarget.ARRAY_BUFFER,
            floatArrayOf(
                -1f, -1f, 0f, 0f,
                 1f, -1f, 1f, 0f,
                 1f,  1f, 1f, 1f,
                -1f, -1f, 0f, 0f,
                 1f,  1f, 1f, 1f,
                -1f,  1f, 0f, 1f
            ),
            GLBufferUsage.STATIC_DRAW
        )
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 4, GLDataType.FLOAT, false, 16, 0))
        gl.viewport(0, 0, 2, 2)
        gl.disable(GLCapability.BLEND)
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 6)

        val px = gl.readPixels(0, 0, 1, 1, GLReadFormat.RGBA8)
        expect((px[3].toInt() and 0xFF) > 200).toBe(true)

        gl.deleteProgram(prog)
        gl.deleteShader(vs)
        gl.deleteShader(fs)
        gl.deleteBuffer(vbo)
        gl.deleteTexture(tex)
    }

    it("covers GpuDoubleBufferedSurface partial dirty region, resize, clean swap skip, and presentFrontBgraBytes", timeoutMs = 10_000L) {
        GpuDevice.ensureDefaultSystemProvidersInstalled()
        val offCtx = GpuDevice.acquireOffscreenContext(preferVulkan = false)
        val surface = GpuDoubleBufferedSurface(width = 16, height = 16, gpuContext = offCtx)
        expect(surface.presentBlitShaderProgram).toBeNotNull()
        expect(surface.gpuContext).toBe(offCtx)
        expect(surface.backendDescription.isNotBlank()).toBe(true)

        // First swap covers full frame; clean second swap returns early
        surface.swapBuffers()
        val firstCount = surface.swapCount
        expect(firstCount).toEqual(1L)
        surface.swapBuffers()
        expect(surface.swapCount).toEqual(1L)

        // Partial dirty region (minX > 0) hits row-span BGRA copy branch
        surface.markBackBufferDirtyRegion(2, 2, 10, 10)
        expect(surface.isBackBufferDirty).toBe(true)
        surface.swapBuffers()
        expect(surface.swapCount).toEqual(2L)
        expect(surface.presentFrontBgraBytes().size).toEqual(16 * 16 * 4)

        // Resize reallocates buffers & marks dirty
        surface.resize(8, 8)
        expect(surface.width).toEqual(8)
        expect(surface.height).toEqual(8)
        surface.swapBuffers()
        expect(surface.ensureFrontBgraBuffer().size).toEqual(8 * 8 * 4)

        val emptyBuf = offCtx.createEmptyTexture(4, 4, PixelFormat.RGBA_8888)
        offCtx.updateTexture(emptyBuf, ImageBuffer(4, 4, PixelFormat.RGBA_8888))
        offCtx.destroyTexture(emptyBuf)
        surface.dispose()
    }
}
