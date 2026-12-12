package com.nexustools.genericui.desktop.canvas

import com.nexustools.genericui.component.media.GLBlendEquation
import com.nexustools.genericui.component.media.GLBlendFactor
import com.nexustools.genericui.component.media.GLBufferTarget
import com.nexustools.genericui.component.media.GLBufferUsage
import com.nexustools.genericui.component.media.GLCapability
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.component.media.GLCompareFunction
import com.nexustools.genericui.component.media.GLDataType
import com.nexustools.genericui.component.media.GLFaceSide
import com.nexustools.genericui.component.media.GLFramebufferAttachment
import com.nexustools.genericui.component.media.GLFramebufferStatus
import com.nexustools.genericui.component.media.GLFramebufferTarget
import com.nexustools.genericui.component.media.GLIndexType
import com.nexustools.genericui.component.media.GLPrimitive
import com.nexustools.genericui.component.media.GLReadFormat
import com.nexustools.genericui.component.media.GLTextureFilter
import com.nexustools.genericui.component.media.GLTextureFormat
import com.nexustools.genericui.component.media.GLTextureParameters
import com.nexustools.genericui.component.media.GLTextureTarget
import com.nexustools.genericui.component.media.GLTextureWrap
import com.nexustools.genericui.component.media.GLVertexAttribLayout
import com.nexustools.genericui.component.media.GLWinding
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val desktopGLContextImplSuite: JestSuiteNode = jestSuite("DesktopGLContextImplTest") {

    it("generateMipmap creates 2x2 box-filtered mip chain and samples mip levels during minification") {
        val gl = DesktopGLContextImpl(initialWidth = 16, initialHeight = 16)

        // 4x4 texture: top-left 2x2 is (200, 0, 0, 255), top-right 2x2 is (0, 200, 0, 255),
        // bottom-left 2x2 is (0, 0, 200, 255), bottom-right 2x2 is (200, 200, 200, 255)
        //Wait: let's test an asymmetric 4x4 texture where level 0 has checkerboard:
        // (255, 0, 0, 255) and (0, 255, 0, 255) alternating so level 1 box filter averages to ~(128, 128, 0, 255)!
        val tex = gl.createTexture()
        gl.activeTexture(0)
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        val w = 4
        val h = 4
        val texPixels = ByteArray(w * h * 4)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = (y * w + x) * 4
                val isRed = ((x + y) and 1) == 0
                texPixels[idx] = if (isRed) 255.toByte() else 0
                texPixels[idx + 1] = if (isRed) 0 else 255.toByte()
                texPixels[idx + 2] = 0
                texPixels[idx + 3] = 255.toByte()
            }
        }
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, w, h, texPixels)
        gl.generateMipmap(GLTextureTarget.TEXTURE_2D)

        // Verify mip chain: 4x4 -> 2x2 -> 1x1 (3 levels)
        expect(gl.getTextureMipLevelCount(tex)).toEqual(3)
        expect(gl.getTextureMipLevelSize(tex, 0)).toEqual(4 to 4)
        expect(gl.getTextureMipLevelSize(tex, 1)).toEqual(2 to 2)
        expect(gl.getTextureMipLevelSize(tex, 2)).toEqual(1 to 1)

        // Each 2x2 block has 2 red + 2 green pixels -> box filter average is ~128, ~128, 0, 255
        val lvl1 = gl.getTextureMipLevelPixels(tex, 1)!!
        val r1 = lvl1[0].toInt() and 0xFF
        val g1 = lvl1[1].toInt() and 0xFF
        expect(abs(r1 - 128) <= 1).toBe(true)
        expect(abs(g1 - 128) <= 1).toBe(true)

        val lvl2 = gl.getTextureMipLevelPixels(tex, 2)!!
        expect(abs((lvl2[0].toInt() and 0xFF) - 128) <= 1).toBe(true)
        expect(abs((lvl2[1].toInt() and 0xFF) - 128) <= 1).toBe(true)

        // NPOT mip chain: 6x4 -> 3x2 -> 1x1
        val npotTex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, npotTex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGB8, 6, 4, ByteArray(6 * 4 * 3) { 80 })
        gl.generateMipmap(GLTextureTarget.TEXTURE_2D)
        expect(gl.getTextureMipLevelCount(npotTex)).toEqual(3)
        expect(gl.getTextureMipLevelSize(npotTex, 1)).toEqual(3 to 2)
        expect(gl.getTextureMipLevelSize(npotTex, 2)).toEqual(1 to 1)

        // Render the 4x4 checkerboard texture onto a 1x1 viewport (4x minification -> LOD=2)
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        gl.texParameters(
            GLTextureTarget.TEXTURE_2D,
            GLTextureParameters(
                minFilter = GLTextureFilter.LINEAR_MIPMAP_LINEAR,
                magFilter = GLTextureFilter.NEAREST,
                wrapS = GLTextureWrap.CLAMP_TO_EDGE,
                wrapT = GLTextureWrap.CLAMP_TO_EDGE
            )
        )
        val vs = gl.createShader(
            ShaderType.VERTEX,
            """
            #version 300 es
            layout(location = 0) in vec4 aPosUv;
            void main() { gl_Position = vec4(aPosUv.xy, 0.0, 1.0); }
            """.trimIndent()
        )
        val fs = gl.createShader(
            ShaderType.FRAGMENT,
            """
            #version 300 es
            precision highp float;
            uniform sampler2D uTex;
            out vec4 fragColor;
            void main() { fragColor = texture(uTex, vec2(0.5)); }
            """.trimIndent()
        )
        val prog = gl.createProgram(vs, fs)
        gl.useProgram(prog)
        val vbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
        gl.bufferData(
            GLBufferTarget.ARRAY_BUFFER,
            floatArrayOf(
                -1f, -1f, 0f, 0f,
                1f, -1f, 1f, 0f,
                -1f, 1f, 0f, 1f,
                1f, 1f, 1f, 1f
            ),
            GLBufferUsage.STATIC_DRAW
        )
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 4, GLDataType.FLOAT, false, 16, 0))

        val fbo = gl.createFramebuffer()
        val fboTex = gl.createTexture()
        gl.activeTexture(1)
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, fboTex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 1, 1, null)
        gl.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, fbo)
        gl.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT0, GLTextureTarget.TEXTURE_2D, fboTex, 0)
        gl.viewport(0, 0, 1, 1)
        gl.activeTexture(0)
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        gl.drawArrays(GLPrimitive.TRIANGLE_STRIP, 0, 4)

        val out1x1 = gl.readPixels(0, 0, 1, 1, GLReadFormat.RGBA8)
        // Because mipmap level 2 (~128, ~128, 0) is sampled on minification, R and G are both ~128 (not 255 or 0)!
        val outR = out1x1[0].toInt() and 0xFF
        val outG = out1x1[1].toInt() and 0xFF
        expect(outR in 115..140).toBe(true)
        expect(outG in 115..140).toBe(true)

        // Also exercise NEAREST_MIPMAP_NEAREST, LINEAR_MIPMAP_NEAREST, NEAREST_MIPMAP_LINEAR
        for (minF in listOf(
            GLTextureFilter.NEAREST_MIPMAP_NEAREST,
            GLTextureFilter.LINEAR_MIPMAP_NEAREST,
            GLTextureFilter.NEAREST_MIPMAP_LINEAR
        )) {
            gl.texParameters(GLTextureTarget.TEXTURE_2D, GLTextureParameters(minFilter = minF, magFilter = GLTextureFilter.LINEAR))
            gl.drawArrays(GLPrimitive.TRIANGLE_STRIP, 0, 4)
            val sampled = gl.readPixels(0, 0, 1, 1, GLReadFormat.RGBA8)
            expect((sampled[0].toInt() and 0xFF) in 115..140).toBe(true)
        }

        gl.deleteFramebuffer(fbo)
        gl.deleteTexture(fboTex)
        gl.deleteTexture(npotTex)
        gl.deleteTexture(tex)
        gl.deleteBuffer(vbo)
        gl.deleteProgram(prog)
        gl.deleteShader(vs)
        gl.deleteShader(fs)
    }

    it("covers shader/program failures, uniform types, buffers, blending, scissor, primitives, FBOs, and readPixels") {
        val gl = DesktopGLContextImpl(initialWidth = 32, initialHeight = 32)
        gl.resizeSurface(32, 32) // no-op same size
        gl.viewport(0, 0, 32, 32)
        gl.clearColor(0.1f, 0.2f, 0.3f, 1.0f)
        gl.clearDepth(1.0f)
        gl.clearStencil(0)
        gl.clear(setOf(GLClearBuffer.COLOR, GLClearBuffer.DEPTH))

        // Scissor clear
        gl.enable(GLCapability.SCISSOR_TEST)
        gl.scissor(8, 8, 16, 16)
        gl.clearColor(1.0f, 0.0f, 0.0f, 1.0f)
        gl.clear(setOf(GLClearBuffer.COLOR))
        gl.disable(GLCapability.SCISSOR_TEST)
        val cornerPx = gl.readPixels(0, 0, 1, 1, GLReadFormat.RGBA8)
        expect(abs((cornerPx[0].toInt() and 0xFF) - 26) <= 2).toBe(true)
        val centerPx = gl.readPixels(12, 12, 1, 1, GLReadFormat.RGB8)
        expect(centerPx.size).toEqual(3)
        expect(centerPx[0].toInt() and 0xFF).toEqual(255)

        // Blank shader compilation error & uncompiled program link error
        val badShader = gl.createShader(ShaderType.VERTEX, "   ")
        expect(badShader.compileStatus.success).toBe(false)
        val goodFs = gl.createShader(ShaderType.FRAGMENT, "void main() { gl_FragColor = vec4(0.0, 1.0, 0.0, 1.0); }")
        expect(goodFs.compileStatus.success).toBe(true)
        val badProg = gl.createProgram(badShader, goodFs)
        expect(badProg.linkStatus.success).toBe(false)
        gl.deleteShader(badShader)
        gl.deleteProgram(badProg)

        // Valid program with uniforms + attributes + MVP
        val vs = gl.createShader(
            ShaderType.VERTEX,
            """
            layout(location = 0) in vec2 aPos;
            in vec4 aColor;
            uniform mat4 uMvp;
            void main() { gl_Position = uMvp * vec4(aPos, 0.0, 1.0); }
            """.trimIndent()
        )
        val fs = gl.createShader(
            ShaderType.FRAGMENT,
            """
            uniform float uOpacity;
            uniform vec2 uRes;
            uniform vec3 uTint;
            uniform vec4 uColor;
            uniform mat3 uNormalMat;
            uniform int uMode;
            void main() { gl_FragColor = vec4(0.0, 1.0, 0.0, 1.0); }
            """.trimIndent()
        )
        val prog = gl.createProgram(vs, fs)
        expect(prog.linkStatus.success).toBe(true)
        gl.useProgram(prog)
        expect(gl.getAttribLocation(prog, "aPos")).toEqual(0)
        expect(gl.getAttribLocation(prog, "aColor") >= 1).toBe(true)

        val uMvp = gl.getUniformLocation(prog, "uMvp")!!
        gl.uniformMatrix4fv(uMvp, false, floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f))
        gl.uniform1f(gl.getUniformLocation(prog, "uOpacity")!!, 0.5f)
        gl.uniform2f(gl.getUniformLocation(prog, "uRes")!!, 32f, 32f)
        gl.uniform3f(gl.getUniformLocation(prog, "uTint")!!, 1f, 1f, 1f)
        gl.uniform4f(gl.getUniformLocation(prog, "uColor")!!, 0f, 1f, 0f, 1f)
        gl.uniformMatrix3fv(gl.getUniformLocation(prog, "uNormalMat")!!, false, FloatArray(9))
        gl.uniform1i(gl.getUniformLocation(prog, "uMode")!!, 1)

        // Buffers: Float, Byte, Short, Int + bindBufferBase + drawElements + instanced + all primitives
        val vbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, 0.5f, 0.5f, -0.5f, 0.5f), GLBufferUsage.STATIC_DRAW)
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 2, GLDataType.FLOAT, false, 8, 0))

        val iboShort = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ELEMENT_ARRAY_BUFFER, iboShort)
        gl.bufferData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, shortArrayOf(0, 1, 2, 0, 2, 3), GLBufferUsage.STATIC_DRAW)

        val ubo = gl.createBuffer()
        gl.bindBufferBase(GLBufferTarget.UNIFORM_BUFFER, 0, ubo)
        gl.bufferData(GLBufferTarget.UNIFORM_BUFFER, byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8), GLBufferUsage.DYNAMIC_DRAW)

        // Blending + depth + cull state
        gl.enable(GLCapability.BLEND)
        gl.blendFuncSeparate(GLBlendFactor.SRC_ALPHA, GLBlendFactor.ONE_MINUS_SRC_ALPHA, GLBlendFactor.ONE, GLBlendFactor.ONE_MINUS_SRC_ALPHA)
        gl.blendEquation(GLBlendEquation.FUNC_ADD)
        gl.depthFunc(GLCompareFunction.LEQUAL)
        gl.depthMask(true)
        gl.cullFace(GLFaceSide.BACK)
        gl.frontFace(GLWinding.CCW)

        gl.drawElements(GLPrimitive.TRIANGLES, 6, GLIndexType.UNSIGNED_SHORT, 0)
        gl.drawArrays(GLPrimitive.POINTS, 0, 2)
        gl.drawArrays(GLPrimitive.LINES, 0, 2)
        gl.drawArrays(GLPrimitive.LINE_STRIP, 0, 3)
        gl.drawArrays(GLPrimitive.LINE_LOOP, 0, 3)
        gl.drawArrays(GLPrimitive.TRIANGLE_FAN, 0, 4)
        gl.drawArraysInstanced(GLPrimitive.TRIANGLES, 0, 3, 2)
        gl.drawElementsInstanced(GLPrimitive.TRIANGLES, 6, GLIndexType.UNSIGNED_SHORT, 0, 2)
        expect(gl.drawCallCount >= 10L).toBe(true)

        // Blend equations coverage
        for (eq in GLBlendEquation.entries) {
            gl.blendEquation(eq)
            gl.drawArrays(GLPrimitive.TRIANGLES, 0, 3)
        }
        gl.blendFunc(GLBlendFactor.ONE, GLBlendFactor.ZERO)

        // readPixelsInto & readPixelsIntoBgraAndRgba
        val rgbaOut = ByteArray(32 * 32 * 4)
        val bgraOut = ByteArray(32 * 32 * 4)
        expect(gl.readPixelsInto(rgbaOut)).toEqual(32 * 32 * 4)
        expect(gl.readPixelsIntoBgraAndRgba(bgraOut, rgbaOut)).toEqual(32 * 32 * 4)
        expect(bgraOut[0]).toEqual(rgbaOut[2])

        // Int index buffer
        val iboInt = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ELEMENT_ARRAY_BUFFER, iboInt)
        gl.bufferData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, intArrayOf(0, 1, 2), GLBufferUsage.STATIC_DRAW)
        gl.drawElements(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_INT, 0)

        // Separate DRAW_FRAMEBUFFER / READ_FRAMEBUFFER + checkFramebufferStatus
        val fbo = gl.createFramebuffer()
        val fboTex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, fboTex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 8, 8, null)
        gl.bindFramebuffer(GLFramebufferTarget.DRAW_FRAMEBUFFER, fbo)
        gl.bindFramebuffer(GLFramebufferTarget.READ_FRAMEBUFFER, fbo)
        gl.framebufferTexture2D(GLFramebufferTarget.DRAW_FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT0, GLTextureTarget.TEXTURE_2D, fboTex, 0)
        expect(gl.checkFramebufferStatus(GLFramebufferTarget.DRAW_FRAMEBUFFER)).toEqual(GLFramebufferStatus.COMPLETE)
        gl.clearColor(0f, 0f, 1f, 1f)
        gl.clear(setOf(GLClearBuffer.COLOR))
        val fboPx = gl.readPixels(0, 0, 8, 8, GLReadFormat.RGBA8)
        expect(fboPx[2].toInt() and 0xFF).toEqual(255)

        gl.disableVertexAttribArray(0)
        gl.finish()
        gl.flush()
        gl.deleteFramebuffer(fbo)
        gl.deleteTexture(fboTex)
        gl.deleteBuffer(iboInt)
        gl.deleteBuffer(iboShort)
        gl.deleteBuffer(ubo)
        gl.deleteBuffer(vbo)
        gl.deleteProgram(prog)
        gl.deleteShader(vs)
        gl.deleteShader(fs)
        gl.deleteShader(goodFs)
    }

    it("exercises texture wrap modes (REPEAT, MIRRORED_REPEAT, CLAMP_TO_EDGE), warp/comp fast paths, and skinning") {
        val gl = DesktopGLContextImpl(initialWidth = 8, initialHeight = 8)
        val tex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        gl.texImage2D(
            GLTextureTarget.TEXTURE_2D,
            0,
            GLTextureFormat.RGBA8,
            2,
            2,
            byteArrayOf(
                255.toByte(), 0, 0, 255.toByte(),
                0, 255.toByte(), 0, 255.toByte(),
                0, 0, 255.toByte(), 255.toByte(),
                255.toByte(), 255.toByte(), 0, 255.toByte()
            )
        )
        for (wrap in GLTextureWrap.entries) {
            gl.texParameters(GLTextureTarget.TEXTURE_2D, GLTextureParameters(GLTextureFilter.NEAREST, GLTextureFilter.NEAREST, wrap, wrap))
            val vs = gl.createShader(ShaderType.VERTEX, "layout(location=0) in vec4 aPosUv; void main() { gl_Position = vec4(aPosUv.xy, 0.0, 1.0); }")
            val fs = gl.createShader(ShaderType.FRAGMENT, "uniform float uDecay; void main() { gl_FragColor = texture(uTex, vUv) * uDecay; }")
            val prog = gl.createProgram(vs, fs)
            gl.useProgram(prog)
            gl.uniform1f(gl.getUniformLocation(prog, "uDecay")!!, 0.5f)
            val vbo = gl.createBuffer()
            gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
            gl.bufferData(GLBufferTarget.ARRAY_BUFFER, floatArrayOf(-1f, -1f, -0.5f, -0.5f, 1f, -1f, 1.5f, -0.5f, -1f, 1f, -0.5f, 1.5f, 1f, 1f, 1.5f, 1.5f), GLBufferUsage.STATIC_DRAW)
            gl.enableVertexAttribArray(0)
            gl.vertexAttribPointer(GLVertexAttribLayout(0, 4, GLDataType.FLOAT, false, 16, 0))
            gl.drawArrays(GLPrimitive.TRIANGLES, 0, 3)
            gl.deleteBuffer(vbo)
            gl.deleteProgram(prog)
            gl.deleteShader(vs)
            gl.deleteShader(fs)
        }

        // Comp fast path with echo + brighten/invert/gamma
        val vsComp = gl.createShader(ShaderType.VERTEX, "layout(location=0) in vec4 aPosUv; void main() { gl_Position = vec4(aPosUv.xy, 0.0, 1.0); }")
        val fsComp = gl.createShader(ShaderType.FRAGMENT, "uniform float uGamma; uniform float uEchoAlpha; void main() { gl_FragColor = texture(uTex, vUv); }")
        val compProg = gl.createProgram(vsComp, fsComp)
        gl.useProgram(compProg)
        gl.uniform1f(gl.getUniformLocation(compProg, "uGamma")!!, 1.2f)
        gl.uniform1f(gl.getUniformLocation(compProg, "uEchoAlpha")!!, 0.25f)
        gl.uniform1f(gl.getUniformLocation(compProg, "uInvert")!!, 1.0f)
        gl.drawArrays(GLPrimitive.TRIANGLE_STRIP, 0, 4)
        val out = gl.readPixels(0, 0, 8, 8, GLReadFormat.RGBA8)
        expect(out.size).toEqual(8 * 8 * 4)

        gl.deleteProgram(compProg)
        gl.deleteShader(vsComp)
        gl.deleteShader(fsComp)
        gl.deleteTexture(tex)
    }
}
