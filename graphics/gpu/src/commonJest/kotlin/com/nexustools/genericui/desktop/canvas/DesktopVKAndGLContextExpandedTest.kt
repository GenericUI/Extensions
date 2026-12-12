package com.nexustools.genericui.desktop.canvas

import com.nexustools.genericui.component.media.GLBlendEquation
import com.nexustools.genericui.component.media.GLBlendFactor
import com.nexustools.genericui.component.media.GLBufferTarget
import com.nexustools.genericui.component.media.GLBufferUsage
import com.nexustools.genericui.component.media.GLCapability
import com.nexustools.genericui.component.media.GLDataType
import com.nexustools.genericui.component.media.GLIndexType
import com.nexustools.genericui.component.media.GLPrimitive
import com.nexustools.genericui.component.media.GLReadFormat
import com.nexustools.genericui.component.media.GLTextureFilter
import com.nexustools.genericui.component.media.GLTextureFormat
import com.nexustools.genericui.component.media.GLTextureParameters
import com.nexustools.genericui.component.media.GLTextureTarget
import com.nexustools.genericui.component.media.GLTextureWrap
import com.nexustools.genericui.component.media.GLVertexAttribLayout
import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKAddressMode
import com.nexustools.genericui.component.media.VKBindGroupDescriptor
import com.nexustools.genericui.component.media.VKBindGroupEntry
import com.nexustools.genericui.component.media.VKBlendState
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKFilter
import com.nexustools.genericui.component.media.VKLoadOp
import com.nexustools.genericui.component.media.VKPrimitiveTopology
import com.nexustools.genericui.component.media.VKRenderPassDescriptor
import com.nexustools.genericui.component.media.VKRenderPipelineDescriptor
import com.nexustools.genericui.component.media.VKSamplerDescriptor
import com.nexustools.genericui.component.media.VKTextureDescriptor
import com.nexustools.genericui.component.media.VKTextureFormat
import com.nexustools.genericui.component.media.VKVertexAttribute
import com.nexustools.genericui.component.media.VKVertexLayout
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val desktopVKAndGLContextExpandedSuite: JestSuiteNode = jestSuite("DesktopVKAndGLContextExpandedTest") {

    it("DesktopVKContextImpl covers buffer copy/fill/read, swapchain resize, render targets, and readPixels") {
        val vk = DesktopVKContextImpl(initialWidth = 16, initialHeight = 16)
        vk.resizeSwapchain(16, 16) // no-op
        vk.resizeSwapchain(24, 20)
        expect(vk.swapchainWidth).toEqual(24)
        expect(vk.swapchainHeight).toEqual(20)

        // Buffer write with offset > 0, auto-grow, copyBuffer, fillBuffer, readBufferBytes
        val bufA = vk.createBuffer(VKBufferDescriptor(8L, setOf(VKBufferUsage.VERTEX, VKBufferUsage.COPY_SRC, VKBufferUsage.COPY_DST)))
        val bufB = vk.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.INDEX, VKBufferUsage.COPY_DST)))
        vk.writeBuffer(bufA, byteArrayOf(10, 20, 30, 40, 50, 60, 70, 80), offsetBytes = 4L) // grows to 12 bytes
        vk.writeBuffer(bufA, floatArrayOf(1.5f, 2.5f), offsetBytes = 4L)
        vk.copyBuffer(bufA, 4L, bufB, 0L, 8L)
        val copied = vk.readBufferBytes(bufB, 0L, 8)
        expect(copied.size).toEqual(8)
        expect(vk.readBufferBytes(bufB, 100L, 4).size).toEqual(0)

        vk.fillBuffer(bufB, 0L, -1L, 0x11223344)
        val filled = vk.readBufferBytes(bufB, 0L, 4)
        expect(filled.toList()).toEqual(listOf(0x44.toByte(), 0x33.toByte(), 0x22.toByte(), 0x11.toByte()))

        // Render target clear + subrect readPixels + BGRA/RGBA conversion
        val rt = vk.createRenderTarget(10, 10, VKTextureFormat.RGBA8_UNORM)
        vk.beginRenderPass(VKRenderPassDescriptor(target = rt, loadOp = VKLoadOp.CLEAR, clearColor = RgbaColor(200, 100, 50, 255)))
        expect(vk.renderPassActive).toBe(true)
        val sub = vk.readPixels(2, 2, 4, 4)
        expect(sub.size).toEqual(4 * 4 * 4)
        expect(sub[0].toInt() and 0xFF).toEqual(200)
        expect(sub[1].toInt() and 0xFF).toEqual(100)
        expect(sub[2].toInt() and 0xFF).toEqual(50)

        val bgra = ByteArray(10 * 10 * 4)
        val rgba = ByteArray(10 * 10 * 4)
        expect(vk.readPixelsIntoBgraAndRgba(bgra, rgba)).toEqual(10 * 10 * 4)
        expect(bgra[0]).toEqual(rgba[2])
        vk.endRenderPass()
        expect(vk.renderPassActive).toBe(false)

        vk.destroyRenderTarget(rt)
        vk.destroyBuffer(bufA)
        vk.destroyBuffer(bufB)
    }

    it("DesktopVKContextImpl rasterizes all topologies, vertex layouts, index types, samplers, blending, and scissor") {
        val vk = DesktopVKContextImpl(initialWidth = 16, initialHeight = 16)
        val vs = vk.createShaderModule(GpuShaderStageSource(ShaderType.VERTEX, glsl450Source = "void main(){}"))
        val fs = vk.createShaderModule(GpuShaderStageSource(ShaderType.FRAGMENT, glsl450Source = "void main(){}"))

        val tex = vk.createTexture(
            VKTextureDescriptor(2, 2, VKTextureFormat.RGBA8_UNORM),
            byteArrayOf(
                255.toByte(), 0, 0, 255.toByte(),
                0, 255.toByte(), 0, 255.toByte(),
                0, 0, 255.toByte(), 255.toByte(),
                255.toByte(), 255.toByte(), 0, 255.toByte()
            )
        )
        val ubo = vk.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.UNIFORM)))
        vk.writeBuffer(ubo, floatArrayOf(0.8f, 0.4f, 0.2f, 0.5f))

        // Exercise 2-attribute RGBA vertex color layout across POINT_LIST, LINE_LIST, LINE_STRIP, TRIANGLE_LIST, TRIANGLE_STRIP
        val vboColor = vk.createBuffer(VKBufferDescriptor(6 * 6 * 4L, setOf(VKBufferUsage.VERTEX)))
        vk.writeBuffer(
            vboColor,
            floatArrayOf(
                -0.8f, -0.8f, 1f, 0f, 0f, 0.8f,
                0.8f, -0.8f, 0f, 1f, 0f, 0.8f,
                0.8f, 0.8f, 0f, 0f, 1f, 0.8f,
                -0.8f, 0.8f, 1f, 1f, 0f, 0.8f,
                -0.5f, 0.0f, 1f, 0f, 1f, 0.8f,
                0.5f, 0.0f, 0f, 1f, 1f, 0.8f
            )
        )
        val colorLayout = VKVertexLayout(
            strideBytes = 24,
            attributes = listOf(
                VKVertexAttribute(0, 2, 0),
                VKVertexAttribute(1, 4, 8)
            )
        )

        val blends = listOf(
            VKBlendState(enabled = false),
            VKBlendState(enabled = true, srcColorFactor = GLBlendFactor.SRC_ALPHA, dstColorFactor = GLBlendFactor.ONE_MINUS_SRC_ALPHA),
            VKBlendState(enabled = true, srcColorFactor = GLBlendFactor.SRC_ALPHA, dstColorFactor = GLBlendFactor.ONE),
            VKBlendState(enabled = true, srcColorFactor = GLBlendFactor.ZERO, dstColorFactor = GLBlendFactor.SRC_ALPHA)
        )

        vk.beginRenderPass(VKRenderPassDescriptor(loadOp = VKLoadOp.CLEAR, clearColor = RgbaColor(10, 10, 10, 255)))
        vk.bindVertexBuffer(vboColor)
        for ((idx, topo) in VKPrimitiveTopology.entries.withIndex()) {
            val pipe = vk.createRenderPipeline(
                VKRenderPipelineDescriptor(vs, fs, colorLayout, topology = topo, blend = blends[idx % blends.size])
            )
            vk.bindPipeline(pipe)
            if (idx % 2 == 1) {
                vk.setScissor(2, 2, 12, 12)
            } else {
                vk.setScissor(0, 0, 16, 16)
            }
            vk.draw(5)
            vk.destroyPipeline(pipe)
        }

        // Textured + UV attribute + sampler wrap/filter modes + UNSIGNED_BYTE / UNSIGNED_SHORT index buffers + >32 indices cache
        val vboUv = vk.createBuffer(VKBufferDescriptor(4 * 4 * 4L, setOf(VKBufferUsage.VERTEX)))
        vk.writeBuffer(
            vboUv,
            floatArrayOf(
                -1f, -1f, -0.2f, -0.2f,
                1f, -1f, 1.2f, -0.2f,
                1f, 1f, 1.2f, 1.2f,
                -1f, 1f, -0.2f, 1.2f
            )
        )
        val uvLayout = VKVertexLayout(
            strideBytes = 16,
            attributes = listOf(VKVertexAttribute(0, 2, 0), VKVertexAttribute(1, 2, 8))
        )
        val iboByte = vk.createBuffer(VKBufferDescriptor(6L, setOf(VKBufferUsage.INDEX)))
        vk.writeBuffer(iboByte, byteArrayOf(0, 1, 2, 0, 2, 3))
        val iboShort = vk.createBuffer(VKBufferDescriptor(36 * 2L, setOf(VKBufferUsage.INDEX)))
        val shortIndices = ByteArray(36 * 2) { i ->
            if (i % 2 == 0) ((i / 2) % 4).toByte() else 0
        }
        vk.writeBuffer(iboShort, shortIndices)

        for (addr in VKAddressMode.entries) {
            for (flt in VKFilter.entries) {
                val sampler = vk.createSampler(VKSamplerDescriptor(flt, flt, addr, addr))
                val bg = vk.createBindGroup(
                    VKBindGroupDescriptor(
                        listOf(
                            VKBindGroupEntry(0, buffer = ubo),
                            VKBindGroupEntry(1, texture = tex),
                            VKBindGroupEntry(2, sampler = sampler)
                        )
                    )
                )
                val texPipe = vk.createRenderPipeline(
                    VKRenderPipelineDescriptor(vs, fs, uvLayout, topology = VKPrimitiveTopology.TRIANGLE_LIST, blend = blends[3])
                )
                vk.bindPipeline(texPipe)
                vk.setBindGroup(0, bg)
                vk.bindVertexBuffer(vboUv)
                vk.bindIndexBuffer(iboByte, GLIndexType.UNSIGNED_BYTE)
                vk.drawIndexed(6)
                // Also exercise >32 vertex index caching path and textured LINE_LIST/POINT_LIST
                vk.bindIndexBuffer(iboShort, GLIndexType.UNSIGNED_SHORT)
                vk.drawIndexed(36)
                vk.destroyPipeline(texPipe)
                vk.destroyBindGroup(bg)
                vk.destroySampler(sampler)
            }
        }
        vk.endRenderPass()
        expect(vk.readPixels(0, 0, 16, 16).size).toEqual(16 * 16 * 4)

        vk.destroyBuffer(iboShort)
        vk.destroyBuffer(iboByte)
        vk.destroyBuffer(vboUv)
        vk.destroyBuffer(vboColor)
        vk.destroyBuffer(ubo)
        vk.destroyTexture(tex)
        vk.destroyShaderModule(vs)
        vk.destroyShaderModule(fs)
    }

    it("DesktopVKContextImpl executes warp quad/triangle fast paths and comp quad fast paths (echo, LUT, blend)") {
        val vk = DesktopVKContextImpl(initialWidth = 8, initialHeight = 8)
        val vs = vk.createShaderModule(GpuShaderStageSource(ShaderType.VERTEX, glsl450Source = "void main(){}"))
        val fsWarp = vk.createShaderModule(GpuShaderStageSource(ShaderType.FRAGMENT, glsl450Source = "uniform float uDecay; void main(){}"))
        val fsComp = vk.createShaderModule(GpuShaderStageSource(ShaderType.FRAGMENT, glsl450Source = "uniform float uEchoAlpha; uniform float uGamma; void main(){}"))

        val tex0 = vk.createTexture(VKTextureDescriptor(8, 8, VKTextureFormat.RGBA8_UNORM), ByteArray(8 * 8 * 4) { 120 })
        val tex1 = vk.createTexture(VKTextureDescriptor(8, 8, VKTextureFormat.RGBA8_UNORM), ByteArray(8 * 8 * 4) { 40 })
        val vbo = vk.createBuffer(VKBufferDescriptor(6 * 4 * 4L, setOf(VKBufferUsage.VERTEX)))
        vk.writeBuffer(
            vbo,
            floatArrayOf(
                -1f, -1f, 0f, 0f,
                1f, -1f, 1f, 0f,
                -1f, 1f, 0f, 1f,
                -1f, 1f, 0f, 1f,
                1f, -1f, 1f, 0f,
                1f, 1f, 1f, 1f
            )
        )
        val layout = VKVertexLayout(16, listOf(VKVertexAttribute(0, 4, 0)))

        val samplerRepeat = vk.createSampler(VKSamplerDescriptor(addressModeU = VKAddressMode.REPEAT, addressModeV = VKAddressMode.REPEAT))
        val samplerClamp = vk.createSampler(VKSamplerDescriptor(addressModeU = VKAddressMode.CLAMP_TO_EDGE, addressModeV = VKAddressMode.CLAMP_TO_EDGE))
        val bgWarpRepeat = vk.createBindGroup(VKBindGroupDescriptor(listOf(VKBindGroupEntry(0, texture = tex0), VKBindGroupEntry(1, sampler = samplerRepeat))))
        val bgCompBlend = vk.createBindGroup(VKBindGroupDescriptor(listOf(VKBindGroupEntry(0, texture = tex0), VKBindGroupEntry(1, texture = tex1), VKBindGroupEntry(2, sampler = samplerClamp))))

        vk.beginRenderPass(VKRenderPassDescriptor())
        vk.bindVertexBuffer(vbo)

        // Warp quad fast path (repeat & clamp) + non-quad triangle warp path
        val warpPipe = vk.createRenderPipeline(VKRenderPipelineDescriptor(vs, fsWarp, layout))
        vk.bindPipeline(warpPipe)
        vk.setBindGroup(0, bgWarpRepeat)
        vk.pushConstants(warpPipe, floatArrayOf(0.8f, 1.0f, 0f, 0f))
        vk.draw(6)
        vk.draw(3) // non-quad triangle fallback -> rasterizeWarpTriangleFast

        // Comp quad fast path: Milkdrop 12-float uniforms with echoOrient 0..3, brighten, darken, solarize, invert, gamma, prevTex blend
        val compPipe = vk.createRenderPipeline(VKRenderPipelineDescriptor(vs, fsComp, layout, blend = VKBlendState(enabled = true)))
        vk.bindPipeline(compPipe)
        vk.setBindGroup(0, bgCompBlend)
        for (orient in 0..3) {
            vk.pushConstants(
                compPipe,
                floatArrayOf(
                    0.5f, // blendProgress < 1 -> prevPixels blend
                    1.4f, // gamma
                    1.2f, // echoZoom
                    0.3f, // echoAlpha
                    orient.toFloat(),
                    1f, // brighten
                    1f, // darken
                    1f, // solarize
                    1f, // invert
                    0f, 0f, 0f // uniforms[11] == 0 -> isMilkdrop12FloatCompUniforms = true
                )
            )
            vk.draw(6)
        }
        // Comp quad with echoAlpha=0 and same-size fast path
        vk.pushConstants(compPipe, floatArrayOf(0.5f, 1.2f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 0f))
        vk.draw(6)
        vk.endRenderPass()

        val out = vk.readPixels(0, 0, 8, 8)
        expect(out.size).toEqual(8 * 8 * 4)

        vk.destroyPipeline(compPipe)
        vk.destroyPipeline(warpPipe)
        vk.destroyBindGroup(bgCompBlend)
        vk.destroyBindGroup(bgWarpRepeat)
        vk.destroySampler(samplerClamp)
        vk.destroySampler(samplerRepeat)
        vk.destroyBuffer(vbo)
        vk.destroyTexture(tex1)
        vk.destroyTexture(tex0)
        vk.destroyShaderModule(fsComp)
        vk.destroyShaderModule(fsWarp)
        vk.destroyShaderModule(vs)
    }

    it("DesktopGLContextImpl covers non-float vertex attributes, skeletal skinning, separate MVP matrices, mip insertion, and fast paths") {
        val gl = DesktopGLContextImpl(initialWidth = 8, initialHeight = 8)
        gl.viewport(0, 0, 12, 12) // auto-resizes surface when no FBO bound
        expect(gl.surfaceWidth).toEqual(12)

        // Explicit mip level insertion > 0
        val tex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 4, 4, ByteArray(4 * 4 * 4) { 100 })
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 2, GLTextureFormat.RGBA8, 1, 1, ByteArray(4) { 200.toByte() })
        expect(gl.getTextureMipLevelCount(tex)).toEqual(3)

        // Skeletal skinning + separate uModelMatrix/uViewMatrix/uProjectionMatrix + uOpacity + non-float BYTE/SHORT attribs
        val vsSkin = gl.createShader(
            ShaderType.VERTEX,
            """
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec4 aColor;
            layout(location = 2) in vec4 skinIndex;
            layout(location = 3) in vec4 skinWeight;
            uniform int uUseSkinning;
            uniform mat4 uBindMatrix;
            uniform mat4 uBindMatrixInverse;
            uniform mat4 uBoneMatrices[2];
            uniform mat4 uModelMatrix;
            uniform mat4 uViewMatrix;
            uniform mat4 uProjectionMatrix;
            void main() { gl_Position = uProjectionMatrix * uViewMatrix * uModelMatrix * vec4(aPos, 1.0); }
            """.trimIndent()
        )
        val fsLit = gl.createShader(
            ShaderType.FRAGMENT,
            """
            uniform float uOpacity;
            void main() { gl_FragColor = vec4(0.25, 0.50, 0.75, 1.0); }
            """.trimIndent()
        )
        val prog = gl.createProgram(vsSkin, fsLit)
        gl.useProgram(prog)
        val ident = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        gl.uniform1i(gl.getUniformLocation(prog, "uUseSkinning")!!, 1)
        gl.uniformMatrix4fv(gl.getUniformLocation(prog, "uBindMatrix")!!, false, ident)
        gl.uniformMatrix4fv(gl.getUniformLocation(prog, "uBindMatrixInverse")!!, false, ident)
        gl.uniformMatrix4fv(gl.getUniformLocation(prog, "uBoneMatrices")!!, false, ident + ident)
        gl.uniformMatrix4fv(gl.getUniformLocation(prog, "uModelMatrix")!!, false, ident)
        gl.uniformMatrix4fv(gl.getUniformLocation(prog, "uViewMatrix")!!, false, ident)
        gl.uniformMatrix4fv(gl.getUniformLocation(prog, "uProjectionMatrix")!!, false, ident)
        gl.uniform1f(gl.getUniformLocation(prog, "uOpacity")!!, 0.75f)

        val posBuf = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, posBuf)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, floatArrayOf(-0.8f, -0.8f, 0f, 0.8f, -0.8f, 0f, 0f, 0.8f, 0f), GLBufferUsage.STATIC_DRAW)
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 3, GLDataType.FLOAT, false, 12, 0))

        // Normalized UNSIGNED_BYTE color buffer + SHORT skinIndex + UNSIGNED_SHORT skinWeight
        val colBuf = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, colBuf)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, byteArrayOf(-1, 0, 0, -1, 0, -1, 0, -1, 0, 0, -1, -1), GLBufferUsage.STATIC_DRAW)
        gl.enableVertexAttribArray(1)
        gl.vertexAttribPointer(GLVertexAttribLayout(1, 4, GLDataType.UNSIGNED_BYTE, true, 4, 0))

        val siBuf = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, siBuf)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, shortArrayOf(0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0), GLBufferUsage.STATIC_DRAW)
        gl.enableVertexAttribArray(2)
        gl.vertexAttribPointer(GLVertexAttribLayout(2, 4, GLDataType.SHORT, false, 8, 0))

        val swBuf = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, swBuf)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, shortArrayOf(Short.MAX_VALUE, 0, 0, 0, Short.MAX_VALUE, 0, 0, 0, Short.MAX_VALUE, 0, 0, 0), GLBufferUsage.STATIC_DRAW)
        gl.enableVertexAttribArray(3)
        gl.vertexAttribPointer(GLVertexAttribLayout(3, 4, GLDataType.UNSIGNED_SHORT, true, 8, 0))

        // Additive blend fast path + all GLBlendFactor variants
        gl.enable(GLCapability.BLEND)
        gl.blendEquation(GLBlendEquation.FUNC_ADD)
        gl.blendFunc(GLBlendFactor.SRC_ALPHA, GLBlendFactor.ONE)
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 3)

        for (factor in listOf(
            GLBlendFactor.SRC_COLOR,
            GLBlendFactor.ONE_MINUS_SRC_COLOR,
            GLBlendFactor.DST_COLOR,
            GLBlendFactor.ONE_MINUS_DST_COLOR,
            GLBlendFactor.DST_ALPHA,
            GLBlendFactor.ONE_MINUS_DST_ALPHA,
            GLBlendFactor.SRC_ALPHA_SATURATE
        )) {
            gl.blendFunc(factor, GLBlendFactor.ONE_MINUS_SRC_ALPHA)
            gl.drawArrays(GLPrimitive.TRIANGLES, 0, 3)
        }

        // Comp fast path with prevTex on unit 1, uBlendProgress < 1, uDarken, uSolarize, echoOrient 3
        val prevTex = gl.createTexture()
        gl.activeTexture(1)
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, prevTex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 12, 12, ByteArray(12 * 12 * 4) { 60 })
        gl.activeTexture(0)
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 12, 12, ByteArray(12 * 12 * 4) { 180.toByte() })

        val vsComp = gl.createShader(ShaderType.VERTEX, "void main() { gl_Position = vec4(0.0); }")
        val fsComp = gl.createShader(ShaderType.FRAGMENT, "uniform float uEchoAlpha; void main() { gl_FragColor = vec4(1.0); }")
        val compProg = gl.createProgram(vsComp, fsComp)
        gl.useProgram(compProg)
        gl.disable(GLCapability.BLEND)
        gl.uniform1f(gl.getUniformLocation(compProg, "uBlendProgress")!!, 0.5f)
        gl.uniform1f(gl.getUniformLocation(compProg, "uEchoAlpha")!!, 0.2f)
        gl.uniform1f(gl.getUniformLocation(compProg, "uEchoOrient")!!, 3.0f)
        gl.uniform1f(gl.getUniformLocation(compProg, "uDarken")!!, 1.0f)
        gl.uniform1f(gl.getUniformLocation(compProg, "uSolarize")!!, 1.0f)
        gl.disableVertexAttribArray(0)
        gl.disableVertexAttribArray(1)
        gl.disableVertexAttribArray(2)
        gl.disableVertexAttribArray(3)
        gl.drawArrays(GLPrimitive.TRIANGLE_STRIP, 0, 4)

        // Subrect readPixels + partial readPixelsInto
        val sub = gl.readPixels(1, 1, 4, 4, GLReadFormat.RGBA8)
        expect(sub.size).toEqual(4 * 4 * 4)
        val partial = ByteArray(16)
        expect(gl.readPixelsInto(partial)).toEqual(16)

        // UNSIGNED_BYTE drawElements
        val iboByte = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ELEMENT_ARRAY_BUFFER, iboByte)
        gl.bufferData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, byteArrayOf(0, 1, 2), GLBufferUsage.STATIC_DRAW)
        gl.drawElements(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_BYTE, 0)

        gl.deleteBuffer(iboByte)
        gl.deleteProgram(compProg)
        gl.deleteShader(vsComp)
        gl.deleteShader(fsComp)
        gl.deleteBuffer(swBuf)
        gl.deleteBuffer(siBuf)
        gl.deleteBuffer(colBuf)
        gl.deleteBuffer(posBuf)
        gl.deleteProgram(prog)
        gl.deleteShader(vsSkin)
        gl.deleteShader(fsLit)
        gl.deleteTexture(prevTex)
        gl.deleteTexture(tex)
    }
}
