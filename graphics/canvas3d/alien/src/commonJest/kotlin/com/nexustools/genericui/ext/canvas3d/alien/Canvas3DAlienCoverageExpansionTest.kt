package com.nexustools.genericui.ext.canvas3d.alien

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.Canvas3DConfig
import com.nexustools.genericui.component.media.GLBlendEquation
import com.nexustools.genericui.component.media.GLBlendFactor
import com.nexustools.genericui.component.media.GLBufferTarget
import com.nexustools.genericui.component.media.GLBufferUsage
import com.nexustools.genericui.component.media.GLCapability
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.component.media.GLCompareFunction
import com.nexustools.genericui.component.media.GLCompileStatus
import com.nexustools.genericui.component.media.GLContextAttributes
import com.nexustools.genericui.component.media.GLContextVersion
import com.nexustools.genericui.component.media.GLDataType
import com.nexustools.genericui.component.media.GLFaceSide
import com.nexustools.genericui.component.media.GLFramebufferAttachment
import com.nexustools.genericui.component.media.GLFramebufferStatus
import com.nexustools.genericui.component.media.GLFramebufferTarget
import com.nexustools.genericui.component.media.GLIndexType
import com.nexustools.genericui.component.media.GLPrimitive
import com.nexustools.genericui.component.media.GLReadFormat
import com.nexustools.genericui.component.media.GLShader
import com.nexustools.genericui.component.media.GLShadingLanguage
import com.nexustools.genericui.component.media.GLTextureFilter
import com.nexustools.genericui.component.media.GLTextureFormat
import com.nexustools.genericui.component.media.GLTextureParameters
import com.nexustools.genericui.component.media.GLTextureTarget
import com.nexustools.genericui.component.media.GLTextureWrap
import com.nexustools.genericui.component.media.GLVertexAttribLayout
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.canvas.DesktopGLContextImpl
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CancellationException

private inline fun expectThrows(block: () -> Unit): Boolean {
    return try {
        block()
        false
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        true
    }
}

@JestSuite
val canvas3DAlienCoverageExpansionSuite: JestSuiteNode = jestSuite("Canvas3DAlienCoverageExpansionTest") {

    afterEach {
        Canvas3DAlienExtension.unregister()
        Canvas3DRegistry.resetForTesting()
        GenericUI.activeFactory = null
    }

    it("covers Canvas3DAlienExtension fallback registry provider across GLES versions and Vulkan") {
        Canvas3DRegistry.resetForTesting()
        Canvas3DAlienExtension.register()
        expect(Canvas3DRegistry.hasProvider()).toBe(true)

        val sup = Canvas3DRegistry.detectSupport(GpuBackendType.OPENGL_ES)
        expect(sup.hardwareAvailable).toBe(false)
        expect(sup.softwareAvailable).toBe(true)

        for (ver in listOf(GLContextVersion.ES_3_0, GLContextVersion.ES_3_1, GLContextVersion.ES_3_2)) {
            val ctx = Canvas3DRegistry.createRenderContext(
                backend = GpuBackendType.OPENGL_ES,
                accelerationPolicy = GpuAccelerationPolicy.SOFTWARE_ONLY,
                config = Canvas3DConfig(gl = GLContextAttributes(version = ver)),
                width = 24,
                height = 24
            ) as AlienOffscreenGlContext
            val expectedLang = when (ver) {
                GLContextVersion.ES_3_0 -> GLShadingLanguage.GLSL_ES_300
                GLContextVersion.ES_3_1 -> GLShadingLanguage.GLSL_ES_310
                GLContextVersion.ES_3_2 -> GLShadingLanguage.GLSL_ES_320
            }
            expect(ctx.contextInfo.shadingLanguage).toEqual(expectedLang)
            ctx.flush()
        }

        val vkCtx = Canvas3DRegistry.createRenderContext(
            backend = GpuBackendType.VULKAN,
            accelerationPolicy = GpuAccelerationPolicy.SOFTWARE_ONLY,
            width = 16,
            height = 16
        )
        expect(vkCtx).toBeNotNull()

        val canvas = Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY,
            width = 32,
            height = 24
        )
        val realized = Canvas3DRegistry.createCanvas3DNative(canvas) as Canvas3DAlienImpl
        expect(realized.getSurfaceWidth()).toEqual(32)
        expect(realized.getSurfaceHeight()).toEqual(24)
        realized.dispose()
    }

    it("covers AlienOffscreenGlContext hardwareDelegate forwarding paths with DesktopGLContextImpl", timeoutMs = 15_000L) {
        val delegate = DesktopGLContextImpl(initialWidth = 32, initialHeight = 32)
        val ctx = AlienOffscreenGlContext(
            config = GLContextAttributes(version = GLContextVersion.ES_3_1, depth = true, stencil = true),
            initialWidth = 32,
            initialHeight = 32,
            hardwareDelegate = delegate
        )
        val vsSrc = "#version 300 es\nlayout(location=0) in vec2 aPos;\nvoid main(){ gl_Position = vec4(aPos, 0.0, 1.0); }"
            val fsSrc = "#version 300 es\nprecision mediump float;\nuniform vec4 uC;\nuniform vec3 uV3;\nuniform vec2 uV2;\nuniform float uF;\nuniform int uI;\nuniform mat3 uM3;\nuniform mat4 uM4;\nout vec4 o;\nvoid main(){ o = uC + vec4(uV3, uF); }"
            val vs = ctx.createShader(ShaderType.VERTEX)
            ctx.shaderSource(vs, vsSrc)
            expect(ctx.compileShader(vs).compileStatus.success).toBe(true)
            val fs = ctx.createShader(ShaderType.FRAGMENT, fsSrc)
            expect(fs.compileStatus.success).toBe(true)

            val prog = ctx.createProgram(vs, fs)
            expect(prog.linkStatus.success).toBe(true)
            ctx.useProgram(prog)
            ctx.getAttribLocation(prog, "aPos")
            ctx.getUniformBlockIndex(prog, "MissingBlock")
            ctx.uniformBlockBinding(prog, 0, 0)
            ctx.getUniformLocation(prog, "uC")?.let { ctx.uniform4f(it, 0.8f, 0.2f, 0.1f, 1.0f) }
            ctx.getUniformLocation(prog, "uV3")?.let { ctx.uniform3f(it, 0.1f, 0.1f, 0.1f) }
            ctx.getUniformLocation(prog, "uV2")?.let { ctx.uniform2f(it, 0.1f, 0.1f) }
            ctx.getUniformLocation(prog, "uF")?.let { ctx.uniform1f(it, 0.5f) }
            ctx.getUniformLocation(prog, "uI")?.let { ctx.uniform1i(it, 0) }
            ctx.getUniformLocation(prog, "uM3")?.let { ctx.uniformMatrix3fv(it, false, FloatArray(9)) }
            ctx.getUniformLocation(prog, "uM4")?.let { ctx.uniformMatrix4fv(it, false, FloatArray(16)) }

            val vbo = ctx.createBuffer()
            ctx.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
            ctx.bufferData(GLBufferTarget.ARRAY_BUFFER, floatArrayOf(-1f, -1f, 1f, -1f, 0f, 1f), GLBufferUsage.STATIC_DRAW)
            ctx.bufferData(GLBufferTarget.UNIFORM_BUFFER, intArrayOf(1, 2, 3), GLBufferUsage.DYNAMIC_DRAW)
            ctx.bufferData(GLBufferTarget.COPY_READ_BUFFER, shortArrayOf(1, 2, 3), GLBufferUsage.STATIC_DRAW)
            ctx.bufferData(GLBufferTarget.COPY_WRITE_BUFFER, byteArrayOf(1, 2, 3, 4), GLBufferUsage.STATIC_DRAW)
            ctx.bindBufferBase(GLBufferTarget.UNIFORM_BUFFER, 0, vbo)
            expect(expectThrows { ctx.bufferSubData(GLBufferTarget.ARRAY_BUFFER, 0, byteArrayOf(1)) }).toBe(true)

            ctx.enableVertexAttribArray(0)
            ctx.vertexAttribPointer(GLVertexAttribLayout(0, 2, GLDataType.FLOAT))

            val ibo = ctx.createBuffer()
            ctx.bindBuffer(GLBufferTarget.ELEMENT_ARRAY_BUFFER, ibo)
            ctx.bufferData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, shortArrayOf(0, 1, 2), GLBufferUsage.STATIC_DRAW)

            val tex = ctx.createTexture()
            ctx.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
            ctx.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 4, 4, ByteArray(64) { -1 })
            ctx.texParameters(GLTextureTarget.TEXTURE_2D, GLTextureParameters())

            val fbo = ctx.createFramebuffer()
            ctx.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, fbo)
            ctx.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT0, GLTextureTarget.TEXTURE_2D, tex)
            expect(ctx.checkFramebufferStatus(GLFramebufferTarget.FRAMEBUFFER)).toEqual(GLFramebufferStatus.COMPLETE)
            ctx.bindFramebuffer(GLFramebufferTarget.DRAW_FRAMEBUFFER, null)
            ctx.bindFramebuffer(GLFramebufferTarget.READ_FRAMEBUFFER, null)

            ctx.drawArraysInstanced(GLPrimitive.TRIANGLES, 0, 3, 1)
            ctx.drawArraysInstanced(GLPrimitive.TRIANGLES, 0, 3, 2)
            ctx.drawElementsInstanced(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_SHORT, 0, 1)
            ctx.drawElementsInstanced(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_SHORT, 0, 2)

            expect(ctx.readPixels(0, 0, 32, 32, GLReadFormat.RGBA8).size).toEqual(32 * 32 * 4)
            ctx.resizeSurface(24, 24)
            ctx.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, fbo)
            ctx.deleteFramebuffer(fbo)
            ctx.deleteTexture(tex)
            ctx.deleteBuffer(vbo)
            ctx.deleteBuffer(ibo)
    }

    it("covers AlienOffscreenGlContext GLSL built-ins, custom functions, control flow, clipping, blend/depth/cull/scissor, and buffer vertex types", timeoutMs = 15_000L) {
        val ctx = AlienOffscreenGlContext(
            config = GLContextAttributes(version = GLContextVersion.ES_3_2, depth = true, stencil = true),
            initialWidth = 40,
            initialHeight = 40
        )
        // Validation / error branches
            expect(expectThrows { ctx.viewport(0, 0, -1, 10) }).toBe(true)
            expect(expectThrows { ctx.scissor(0, 0, 10, -1) }).toBe(true)
            expect(expectThrows { ctx.shaderSource(GLShader(99999, ShaderType.VERTEX, GLCompileStatus(false)), "") }).toBe(true)
            expect(expectThrows { ctx.compileShader(GLShader(99999, ShaderType.VERTEX, GLCompileStatus(false))) }).toBe(true)
            expect(expectThrows { ctx.bindVertexArray(99999) }).toBe(true)
            expect(expectThrows { ctx.vertexAttribPointer(GLVertexAttribLayout(0, 2, GLDataType.FLOAT)) }).toBe(true)
            expect(expectThrows { ctx.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, -1, 4, null) }).toBe(true)
            expect(expectThrows { ctx.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 4, 4, null) }).toBe(true)

            val blankVs = ctx.createShader(ShaderType.VERTEX, "   ")
            expect(blankVs.compileStatus.success).toBe(false)
            val noMainFs = ctx.createShader(ShaderType.FRAGMENT, "#version 300 es\nfloat f(float x){ return x; }")
            expect(noMainFs.compileStatus.success).toBe(false)
            val badLinkProg = ctx.createProgram(blankVs, noMainFs)
            expect(badLinkProg.linkStatus.success).toBe(false)
            expect(expectThrows { ctx.drawArrays(GLPrimitive.TRIANGLES, 0, 3) }).toBe(true)
            ctx.useProgram(badLinkProg)
            expect(expectThrows { ctx.drawArrays(GLPrimitive.TRIANGLES, 0, 3) }).toBe(true)

            // Scissor-restricted clear (COLOR + DEPTH + STENCIL)
            ctx.enable(GLCapability.SCISSOR_TEST)
            ctx.scissor(4, 4, 20, 20)
            ctx.clearColor(0.1f, 0.2f, 0.3f, 1.0f)
            ctx.clearDepth(0.9f)
            ctx.clearStencil(3)
            ctx.clear(setOf(GLClearBuffer.COLOR, GLClearBuffer.DEPTH, GLClearBuffer.STENCIL))
            ctx.disable(GLCapability.SCISSOR_TEST)

            // Texture wrapping CLAMP_TO_EDGE + MIRRORED_REPEAT
            val tex = ctx.createTexture()
            ctx.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
            ctx.texImage2D(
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
            ctx.texParameters(
                GLTextureTarget.TEXTURE_2D,
                GLTextureParameters(
                    minFilter = GLTextureFilter.LINEAR,
                    magFilter = GLTextureFilter.NEAREST,
                    wrapS = GLTextureWrap.CLAMP_TO_EDGE,
                    wrapT = GLTextureWrap.MIRRORED_REPEAT
                )
            )

            // FBO attachments + INCOMPLETE_DIMENSIONS + deleteFramebuffer
            val fbo = ctx.createFramebuffer()
            ctx.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, fbo)
            expect(expectThrows {
                val tex2 = ctx.createTexture()
                ctx.bindTexture(GLTextureTarget.TEXTURE_2D, tex2)
                ctx.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 4, 4, ByteArray(64))
                ctx.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT2, GLTextureTarget.TEXTURE_2D, tex2)
                ctx.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT3, GLTextureTarget.TEXTURE_2D, tex2)
                ctx.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT0, GLTextureTarget.TEXTURE_2D, tex)
                ctx.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT1, GLTextureTarget.TEXTURE_2D, tex2)
                expect(ctx.checkFramebufferStatus(GLFramebufferTarget.FRAMEBUFFER)).toEqual(GLFramebufferStatus.INCOMPLETE_DIMENSIONS)
                ctx.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.STENCIL_ATTACHMENT, GLTextureTarget.TEXTURE_2D, tex)
                ctx.deleteTexture(tex2)
                ctx.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, null)
                ctx.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT0, GLTextureTarget.TEXTURE_2D, tex)
            }).toBe(true)
            ctx.deleteFramebuffer(fbo)

            // Rich GLSL shader exercising const, user function, mat3/mat4, operators, swizzle write, array indexing, and math built-ins
            val richVs = ctx.createShader(
                ShaderType.VERTEX,
                """
                #version 300 es
                const float Z_BIAS = 0.05;
                layout(location = 0) in vec3 aPos;
                layout(location = 1) in vec2 aUv;
                layout(location = 2) in vec4 aTiny;
                uniform mat4 uMvp;
                uniform mat3 uNormalMat;
                uniform vec2 uScale;
                out vec2 vUv;
                out vec3 vNormal;
                void main() {
                    vec3 n = normalize(uNormalMat * vec3(0.0, 0.0, 1.0));
                    vNormal = n;
                    vUv = aUv * uScale;
                    vec4 pos = uMvp * vec4(aPos.xy, aPos.z - Z_BIAS, 1.0);
                    gl_Position = pos + vec4(0.0, 0.0, 0.0, 0.0 * aTiny[0]);
                }
                """.trimIndent()
            )
            val richFs = ctx.createShader(
                ShaderType.FRAGMENT,
                """
                #version 300 es
                precision highp float;
                const float GAIN = 0.75;
                uniform sampler2D uTex;
                uniform Params { float uBias; };
                in vec2 vUv;
                in vec3 vNormal;
                out vec4 fragColor;

                vec4 computeTone(vec2 uv, float factor) {
                    vec4 acc = vec4(0.0);
                    acc.xy = vec2(clamp(uv.x, 0.0, 1.0), clamp(uv.y, 0.0, 1.0));
                    if (factor > 0.5 && true || false) {
                        acc.z = factor;
                    } else {
                        acc.z = 0.2;
                    }
                    acc.w = 1.0;
                    return acc;
                }

                void main() {
                    if (vUv.x < -10.0) { discard; }
                    float s = float(1) + float(int(2.4)) + float(bool(1));
                    s += 1.0; s -= 0.5; s *= 1.0; s /= 2.0;
                    float rem = s % 2.0;
                    float m = min(max(abs(-0.4), sign(0.2)), ceil(0.3) + floor(1.8) + round(0.4) + fract(1.25));
                    float tr = sin(radians(30.0)) + cos(degrees(0.1)) + tan(0.1) + asin(0.2) + acos(0.5) + atan(1.0, 1.0) + atan(0.5);
                    float pw = pow(2.0, 2.0) + exp(0.0) + log(1.0) + sqrt(4.0) + inversesqrt(4.0) + mod(3.5, 2.0);
                    float st = step(0.1, 0.5) + smoothstep(0.0, 1.0, 0.5) + mix(0.0, 1.0, 0.5);
                    vec3 cr = cross(vec3(1.0, 0.0, 0.0), vec3(0.0, 1.0, 0.0));
                    vec3 rf = reflect(vec3(0.0, -1.0, 0.0), vec3(0.0, 1.0, 0.0));
                    vec3 rfr = refract(vec3(0.0, -1.0, 0.0), vec3(0.0, 1.0, 0.0), 0.8);
                    float dp = dot(cr, rf) + length(rfr) + distance(vec2(0.0), vec2(1.0, 0.0));
                    vec3 der = dFdx(vNormal) + dFdy(vNormal) + fwidth(vNormal);
                    mat3 id3 = mat3(1.0);
                    mat4 id4 = mat4(1.0);
                    mat3 scaled3 = id3 * 0.5;
                    mat4 prod4 = id4 * id4;
                    vec4 sampled = texture(uTex, vUv * 2.5 - 0.5);
                    vec4 tone = computeTone(vUv, GAIN);
                    for (int k = 0; k < 2; k++) {
                        tone.x += 0.01 * float(k);
                    }
                    if (!(rem < 0.0)) {
                        fragColor = vec4(
                            clamp(sampled.r * 0.5 + tone.x * 0.3 + der.x + prod4[0].x * 0.0 + scaled3[0].x * 0.0 + m * 0.01, 0.0, 1.0),
                            clamp(sampled.g * 0.5 + tone.y * 0.3 + tr * 0.01 + st * 0.01, 0.0, 1.0),
                            clamp(tone.z + pw * 0.01 + dp * 0.01, 0.0, 1.0),
                            1.0
                        );
                    }
                }
                """.trimIndent()
            )
            expect(richVs.compileStatus.success).toBe(true)
            expect(richFs.compileStatus.success).toBe(true)
            val richProg = ctx.createProgram(richVs, richFs)
            expect(richProg.linkStatus.success).toBe(true)
            ctx.useProgram(richProg)

            val m3Loc = ctx.getUniformLocation(richProg, "uNormalMat")!!
            expect(expectThrows { ctx.uniformMatrix3fv(m3Loc, false, FloatArray(4)) }).toBe(true)
            ctx.uniformMatrix3fv(m3Loc, true, floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f))
            val m4Loc = ctx.getUniformLocation(richProg, "uMvp")!!
            expect(expectThrows { ctx.uniformMatrix4fv(m4Loc, false, FloatArray(8)) }).toBe(true)
            ctx.uniformMatrix4fv(m4Loc, true, floatArrayOf(1f,0f,0f,0f, 0f,1f,0f,0f, 0f,0f,1f,0f, 0f,0f,0f,1f))
            ctx.getUniformLocation(richProg, "uScale")?.let { ctx.uniform2f(it, 1f, 1f) }
            ctx.getUniformLocation(richProg, "uTex")?.let { ctx.uniform1i(it, 0) }
            ctx.bindTexture(GLTextureTarget.TEXTURE_2D, tex)

            // Triangle with one vertex behind near plane (z = -2.0) to exercise near-plane polygon clipping!
            val posVbo = ctx.createBuffer()
            ctx.bindBuffer(GLBufferTarget.ARRAY_BUFFER, posVbo)
            ctx.bufferData(
                GLBufferTarget.ARRAY_BUFFER,
                floatArrayOf(
                    -1f, -1f, -2.0f,
                     1f, -1f,  0.1f,
                     0f,  1f,  0.1f
                ),
                GLBufferUsage.STATIC_DRAW
            )
            ctx.enableVertexAttribArray(0)
            ctx.vertexAttribPointer(GLVertexAttribLayout(0, 3, GLDataType.FLOAT))

            // UV buffer using UNSIGNED_SHORT normalized
            val uvVbo = ctx.createBuffer()
            ctx.bindBuffer(GLBufferTarget.ARRAY_BUFFER, uvVbo)
            ctx.bufferData(
                GLBufferTarget.ARRAY_BUFFER,
                shortArrayOf(0, 0, Short.MAX_VALUE, 0, 16000, Short.MAX_VALUE),
                GLBufferUsage.STATIC_DRAW
            )
            ctx.enableVertexAttribArray(1)
            ctx.vertexAttribPointer(GLVertexAttribLayout(1, 2, GLDataType.UNSIGNED_SHORT, normalized = true))

            // Tiny buffer using HALF_FLOAT & BYTE via bufferSubData
            val tinyVbo = ctx.createBuffer()
            ctx.bindBuffer(GLBufferTarget.ARRAY_BUFFER, tinyVbo)
            ctx.bufferData(GLBufferTarget.ARRAY_BUFFER, ByteArray(16), GLBufferUsage.STATIC_DRAW)
            ctx.bufferSubData(GLBufferTarget.ARRAY_BUFFER, 0, byteArrayOf(0x00, 0x3C, 0x00, 0x3C)) // 1.0 in half-float
            expect(expectThrows { ctx.bufferSubData(GLBufferTarget.ARRAY_BUFFER, 12, byteArrayOf(1, 2, 3, 4, 5)) }).toBe(true)
            ctx.enableVertexAttribArray(2)
            ctx.vertexAttribPointer(GLVertexAttribLayout(2, 1, GLDataType.HALF_FLOAT))

            // Exercise depth functions, blend equations, blend factors, and face culling
            ctx.enable(GLCapability.DEPTH_TEST)
            ctx.enable(GLCapability.BLEND)
            ctx.enable(GLCapability.CULL_FACE)
            ctx.cullFace(GLFaceSide.FRONT_AND_BACK)
            ctx.drawArrays(GLPrimitive.TRIANGLES, 0, 3)

            ctx.cullFace(GLFaceSide.BACK)
            for (df in listOf(
                GLCompareFunction.NEVER, GLCompareFunction.EQUAL, GLCompareFunction.LEQUAL,
                GLCompareFunction.GREATER, GLCompareFunction.NOTEQUAL, GLCompareFunction.GEQUAL, GLCompareFunction.ALWAYS
            )) {
                ctx.depthFunc(df)
                ctx.drawArrays(GLPrimitive.TRIANGLES, 0, 3)
            }

            ctx.blendFunc(GLBlendFactor.SRC_COLOR, GLBlendFactor.ONE_MINUS_DST_COLOR)
            for (eq in listOf(
                GLBlendEquation.FUNC_SUBTRACT,
                GLBlendEquation.FUNC_REVERSE_SUBTRACT,
                GLBlendEquation.MIN,
                GLBlendEquation.MAX
            )) {
                ctx.blendEquation(eq)
                ctx.drawArrays(GLPrimitive.TRIANGLES, 0, 3)
            }

            // Exercise SHORT / BYTE vertex types + EBO out-of-bounds + deleteBuffer VAO cleanup
            val vao = ctx.createVertexArray()
            ctx.bindVertexArray(vao)
            val ibo = ctx.createBuffer()
            ctx.bindBuffer(GLBufferTarget.ELEMENT_ARRAY_BUFFER, ibo)
            ctx.bufferData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, shortArrayOf(0, 1, 2), GLBufferUsage.STATIC_DRAW)
            expect(expectThrows { ctx.drawElements(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_INT, 0) }).toBe(true)
            ctx.deleteBuffer(ibo)
            ctx.deleteVertexArray(vao)

            // Exercise BYTE & SHORT non-normalized/normalized attributes
            ctx.bindBuffer(GLBufferTarget.ARRAY_BUFFER, tinyVbo)
            ctx.vertexAttribPointer(GLVertexAttribLayout(2, 1, GLDataType.BYTE, normalized = true))
            ctx.drawArrays(GLPrimitive.TRIANGLES, 0, 3)
            ctx.vertexAttribPointer(GLVertexAttribLayout(2, 1, GLDataType.SHORT, normalized = true))
            ctx.drawArrays(GLPrimitive.TRIANGLES, 0, 3)

            expect(ctx.readDefaultFramebufferRgba().size).toEqual(40 * 40 * 4)
    }
}
