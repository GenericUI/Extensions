package com.nexustools.genericui.ext.canvas3d.alien

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.Canvas3DConfig
import kotlinx.coroutines.CancellationException
import com.nexustools.genericui.component.media.GLBackendKind
import com.nexustools.genericui.component.media.GLBlendEquation
import com.nexustools.genericui.component.media.GLBlendFactor
import com.nexustools.genericui.component.media.GLBuffer
import com.nexustools.genericui.component.media.GLBufferTarget
import com.nexustools.genericui.component.media.GLBufferUsage
import com.nexustools.genericui.component.media.GLCapability
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.component.media.GLCompareFunction
import com.nexustools.genericui.component.media.GLCompileStatus
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.GLContextAttributes
import com.nexustools.genericui.component.media.GLContextInfo
import com.nexustools.genericui.component.media.GLContextVersion
import com.nexustools.genericui.component.media.GLDataType
import com.nexustools.genericui.component.media.GLFaceSide
import com.nexustools.genericui.component.media.GLFramebuffer
import com.nexustools.genericui.component.media.GLFramebufferAttachment
import com.nexustools.genericui.component.media.GLFramebufferStatus
import com.nexustools.genericui.component.media.GLFramebufferTarget
import com.nexustools.genericui.component.media.GLIndexType
import com.nexustools.genericui.component.media.GLPrimitive
import com.nexustools.genericui.component.media.GLProgram
import com.nexustools.genericui.component.media.GLReadFormat
import com.nexustools.genericui.component.media.GLShader
import com.nexustools.genericui.component.media.GLShadingLanguage
import com.nexustools.genericui.component.media.GLTexture
import com.nexustools.genericui.component.media.GLTextureFilter
import com.nexustools.genericui.component.media.GLTextureFormat
import com.nexustools.genericui.component.media.GLTextureParameters
import com.nexustools.genericui.component.media.GLTextureTarget
import com.nexustools.genericui.component.media.GLTextureWrap
import com.nexustools.genericui.component.media.GLUniformLocation
import com.nexustools.genericui.component.media.GLVertexAttribLayout
import com.nexustools.genericui.component.media.GLWinding
import com.nexustools.genericui.component.media.VKBackendKind
import com.nexustools.genericui.component.media.VKContextInfo
import com.nexustools.genericui.component.media.VKDeviceType
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.desktop.canvas.DesktopVKContextImpl
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.alien.AlienFactory
import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.ext.alien.AlienResolvedVisualStyle
import com.nexustools.genericui.ext.alien.impl.AlienImpl
import com.nexustools.genericui.ext.alien.impl.ContainerAlienImpl
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave8CanvasHostNativeFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave8-test-host"
    private val delegate = AlienFactory(this)
    override fun createApplication(): ApplicationNativeImpl<*> = throw UnsupportedOperationException()
    override fun createWindow(): WindowNativeImpl<*> = throw UnsupportedOperationException()
    override fun createMenuBar() = delegate.createMenuBar()
    override fun createMenu() = delegate.createMenu()
    override fun createMenuItem(checkable: Boolean, radio: Boolean) = delegate.createMenuItem(checkable, radio)
    override fun createContextMenu() = delegate.createContextMenu()
    override fun createDockWorkspace() = delegate.createDockWorkspace()
    override fun createDockArea() = delegate.createDockArea()
    override fun createDockGroup() = delegate.createDockGroup()
    override fun createDockPanel() = delegate.createDockPanel()
    override fun createDockWindow() = delegate.createDockWindow()
    override fun createToolPalette() = delegate.createToolPalette()
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> =
        ContainerAlienImpl(componentClassPrefix = classPrefix, tagName = "div")
    override fun createContainer(classPrefix: String, tagName: String): ContainerNativeImpl<*> =
        ContainerAlienImpl(componentClassPrefix = classPrefix, tagName = tagName)
    override fun createStyledContainer(classPrefix: String, tagName: String) = delegate.createStyledContainer(classPrefix, tagName)
    override fun createStyledComponent(classPrefix: String, tagName: String) = delegate.createStyledComponent(classPrefix, tagName)
    override fun createBookContainer() = delegate.createBookContainer()
    override fun createScrollView() = delegate.createScrollView()
    override fun createDivider() = delegate.createDivider()
    override fun createText(tagName: String, classPrefix: String) = delegate.createText(tagName, classPrefix)
    override fun createMarkdownView() = delegate.createMarkdownView()
    override fun createImage() = delegate.createImage()
    override fun createTable() = delegate.createTable()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> =
        object : ButtonNativeImpl<Any?>, AlienImpl(classPrefix) {
            private var txt = ""
            private var icn: String? = null
            override fun setText(text: String) { txt = text }
            override fun getText(): String = txt
            override fun setIcon(icon: String?) { icn = icon }
            override fun getIcon(): String? = icn
        }
    override fun createStyledButton(classPrefix: String) = delegate.createStyledButton(classPrefix)
    override fun createDropdown() = delegate.createDropdown()
    override fun createTextInput(multiline: Boolean) = delegate.createTextInput(multiline)
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String) = delegate.createStyledTextInput(multiline, classPrefix)
    override fun createSelect() = delegate.createSelect()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean) = delegate.createCheckbox(switchStyle, radioStyle)
    override fun createRangeSlider() = delegate.createRangeSlider()
    override fun createTab(closable: Boolean) = delegate.createTab(closable)
    override fun createTabContainer() = delegate.createTabContainer()
    override fun createNavbar() = delegate.createNavbar()
    override fun createBottomNavigationBar() = delegate.createBottomNavigationBar()
    override fun createProgressBar() = delegate.createProgressBar()
    override fun createSpinner() = delegate.createSpinner()
    override fun createPopover() = delegate.createPopover()
    override fun createDialogWindow() = delegate.createDialogWindow()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = throw UnsupportedOperationException()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = throw UnsupportedOperationException()
    override fun createLazyList() = delegate.createLazyList()
    override fun createLazyGrid() = delegate.createLazyGrid()
    override fun createTreeView() = delegate.createTreeView()
    override fun createPermissionManager(): PermissionManagerNativeImpl = throw UnsupportedOperationException()
    override fun createSystemTray(): SystemTrayNativeImpl = throw UnsupportedOperationException()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = throw UnsupportedOperationException()
}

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

private class Wave8FakeHardwareGlContext(
    private val rejectDepthAttachment: Boolean = false
) : GLContext {
    override val contextInfo: GLContextInfo = GLContextInfo(
        backend = GLBackendKind.ANGLE_D3D11,
        version = GLContextVersion.ES_3_0,
        shadingLanguage = GLShadingLanguage.GLSL_ES_300,
        acceleration = GpuAcceleration.HARDWARE,
        renderer = "Wave8FakeHW",
        vendor = "Test"
    )

    private var nextId = 1
    private var boundDrawFbo: Int? = null
    private var boundReadFbo: Int? = null
    private val fboHasDepth = mutableMapOf<Int, Boolean>()
    private val texPixels = mutableMapOf<Int, ByteArray>()
    private var boundTex: Int? = null
    private val fboColor = mutableMapOf<Int, Int>()
    var deletedTextureCount = 0

    override fun viewport(x: Int, y: Int, width: Int, height: Int) {}
    override fun scissor(x: Int, y: Int, width: Int, height: Int) {}
    override fun clearColor(r: Float, g: Float, b: Float, a: Float) {}
    override fun clearDepth(depth: Float) {}
    override fun clearStencil(stencil: Int) {}
    override fun clear(buffers: Set<GLClearBuffer>) {}
    override fun enable(capability: GLCapability) {}
    override fun disable(capability: GLCapability) {}
    override fun blendFunc(sfactor: GLBlendFactor, dfactor: GLBlendFactor) {}
    override fun blendFuncSeparate(srcRGB: GLBlendFactor, dstRGB: GLBlendFactor, srcAlpha: GLBlendFactor, dstAlpha: GLBlendFactor) {}
    override fun blendEquation(mode: GLBlendEquation) {}
    override fun depthFunc(func: GLCompareFunction) {}
    override fun depthMask(flag: Boolean) {}
    override fun cullFace(mode: GLFaceSide) {}
    override fun frontFace(mode: GLWinding) {}
    override fun createShader(type: ShaderType, source: String): GLShader = GLShader(nextId++, type, GLCompileStatus(true))
    override fun deleteShader(shader: GLShader) {}
    override fun createProgram(vertexShader: GLShader, fragmentShader: GLShader): GLProgram = GLProgram(nextId++, GLCompileStatus(true))
    override fun useProgram(program: GLProgram?) {}
    override fun deleteProgram(program: GLProgram) {}
    override fun getAttribLocation(program: GLProgram, name: String): Int = 0
    override fun getUniformLocation(program: GLProgram, name: String): GLUniformLocation = GLUniformLocation(nextId++, name)
    override fun uniform1i(location: GLUniformLocation, v0: Int) {}
    override fun uniform1f(location: GLUniformLocation, v0: Float) {}
    override fun uniform2f(location: GLUniformLocation, v0: Float, v1: Float) {}
    override fun uniform3f(location: GLUniformLocation, v0: Float, v1: Float, v2: Float) {}
    override fun uniform4f(location: GLUniformLocation, v0: Float, v1: Float, v2: Float, v3: Float) {}
    override fun uniformMatrix3fv(location: GLUniformLocation, transpose: Boolean, values: FloatArray) {}
    override fun uniformMatrix4fv(location: GLUniformLocation, transpose: Boolean, values: FloatArray) {}
    override fun createBuffer(): GLBuffer = GLBuffer(nextId++)
    override fun bindBuffer(target: GLBufferTarget, buffer: GLBuffer?) {}
    override fun bufferData(target: GLBufferTarget, data: FloatArray, usage: GLBufferUsage) {}
    override fun bufferData(target: GLBufferTarget, data: IntArray, usage: GLBufferUsage) {}
    override fun bufferData(target: GLBufferTarget, data: ShortArray, usage: GLBufferUsage) {}
    override fun bufferData(target: GLBufferTarget, data: ByteArray, usage: GLBufferUsage) {}
    override fun deleteBuffer(buffer: GLBuffer) {}
    override fun enableVertexAttribArray(index: Int) {}
    override fun disableVertexAttribArray(index: Int) {}
    override fun vertexAttribPointer(layout: GLVertexAttribLayout) {}
    override fun createTexture(): GLTexture = GLTexture(nextId++, 0, 0)
    override fun bindTexture(target: GLTextureTarget, texture: GLTexture?) { boundTex = texture?.id }
    override fun activeTexture(unit: Int) {}
    override fun texImage2D(target: GLTextureTarget, level: Int, format: GLTextureFormat, width: Int, height: Int, bytes: ByteArray?) {
        val id = boundTex ?: return
        texPixels[id] = ByteArray((width.coerceAtLeast(1) * height.coerceAtLeast(1)) * 4)
    }
    override fun texParameters(target: GLTextureTarget, params: GLTextureParameters) {}
    override fun generateMipmap(target: GLTextureTarget) {}
    override fun deleteTexture(texture: GLTexture) {
        deletedTextureCount++
        texPixels.remove(texture.id)
    }
    override fun createFramebuffer(): GLFramebuffer = GLFramebuffer(nextId++)
    override fun bindFramebuffer(target: GLFramebufferTarget, framebuffer: GLFramebuffer?) {
        when (target) {
            GLFramebufferTarget.FRAMEBUFFER -> {
                boundDrawFbo = framebuffer?.id
                boundReadFbo = framebuffer?.id
            }
            GLFramebufferTarget.DRAW_FRAMEBUFFER -> boundDrawFbo = framebuffer?.id
            GLFramebufferTarget.READ_FRAMEBUFFER -> boundReadFbo = framebuffer?.id
        }
    }
    override fun framebufferTexture2D(
        target: GLFramebufferTarget,
        attachment: GLFramebufferAttachment,
        textarget: GLTextureTarget,
        texture: GLTexture,
        level: Int
    ) {
        val fboId = boundDrawFbo ?: return
        if (attachment == GLFramebufferAttachment.COLOR_ATTACHMENT0) {
            fboColor[fboId] = texture.id
        } else if (attachment == GLFramebufferAttachment.DEPTH_ATTACHMENT ||
            attachment == GLFramebufferAttachment.DEPTH_STENCIL_ATTACHMENT
        ) {
            fboHasDepth[fboId] = true
        }
    }
    override fun checkFramebufferStatus(target: GLFramebufferTarget): GLFramebufferStatus {
        val fboId = boundDrawFbo ?: return GLFramebufferStatus.COMPLETE
        if (rejectDepthAttachment && fboHasDepth[fboId] == true) {
            fboHasDepth[fboId] = false
            return GLFramebufferStatus.INCOMPLETE_ATTACHMENT
        }
        return GLFramebufferStatus.COMPLETE
    }
    override fun deleteFramebuffer(framebuffer: GLFramebuffer) {
        fboColor.remove(framebuffer.id)
        fboHasDepth.remove(framebuffer.id)
    }
    override fun drawArrays(mode: GLPrimitive, first: Int, count: Int) {}
    override fun drawElements(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int) {}
    override fun drawArraysInstanced(mode: GLPrimitive, first: Int, count: Int, instanceCount: Int) {}
    override fun drawElementsInstanced(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int, instanceCount: Int) {}
    override fun readPixels(x: Int, y: Int, width: Int, height: Int, format: GLReadFormat): ByteArray {
        val texId = boundReadFbo?.let { fboColor[it] } ?: return ByteArray(width * height * 4)
        return texPixels[texId] ?: ByteArray(width * height * 4)
    }
    override fun finish() {}
    override fun flush() {}
}

@JestSuite
val wave8Canvas3DAlienCoverageSuite: JestSuiteNode = jestSuite("Wave8Canvas3DAlienCoverage") {

    beforeEach {
        Canvas3DRegistry.resetForTesting()
        GenericUI.initialize(Wave8CanvasHostNativeFactory(), "Wave8Canvas3DTestApp")
    }

    afterEach {
        Canvas3DAlienExtension.unregister()
        Canvas3DRegistry.resetForTesting()
        GenericUI.activeFactory = null
    }

    it("covers AlienOffscreenGlContext defaults, shader attach/link errors, FBO slots, and hardwareDelegate depth fallback") {
        // Default constructor params
        val defaultCtx = AlienOffscreenGlContext()
        expect(defaultCtx.surfaceWidth).toEqual(300)
        expect(defaultCtx.surfaceHeight).toEqual(150)

        // attachShader & linkProgram error paths
        val prog = defaultCtx.createProgram()
        val vs = defaultCtx.createShader(ShaderType.VERTEX, "#version 300 es\nvoid main(){ gl_Position = vec4(0.0); }")
        expect(expectThrows { defaultCtx.attachShader(GLProgram(98765, GLCompileStatus(false)), vs) }).toBe(true)
        expect(expectThrows { defaultCtx.attachShader(prog, GLShader(98765, ShaderType.VERTEX, GLCompileStatus(false))) }).toBe(true)
        expect(expectThrows { defaultCtx.linkProgram(GLProgram(98765, GLCompileStatus(false))) }).toBe(true)

        // Unknown / unbound buffer & readPixels errors
        expect(expectThrows { defaultCtx.bufferData(GLBufferTarget.ARRAY_BUFFER, byteArrayOf(1), GLBufferUsage.STATIC_DRAW) }).toBe(true)
        expect(expectThrows { defaultCtx.drawElements(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_SHORT, 0) }).toBe(true)

        // FBO bind DRAW/READ, synthetic FBO id, clear color slot with GLTexture(0), readPixels error on empty FBO
        val fbo1 = defaultCtx.createFramebuffer()
        defaultCtx.bindFramebuffer(GLFramebufferTarget.DRAW_FRAMEBUFFER, fbo1)
        defaultCtx.bindFramebuffer(GLFramebufferTarget.READ_FRAMEBUFFER, fbo1)
        expect(expectThrows { defaultCtx.readPixels(0, 0, 2, 2) }).toBe(true)
        defaultCtx.bindFramebuffer(GLFramebufferTarget.READ_FRAMEBUFFER, GLFramebuffer(88888))
        expect(expectThrows { defaultCtx.readPixels(0, 0, 2, 2) }).toBe(true)
        defaultCtx.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, GLFramebuffer(77777))
        defaultCtx.framebufferTexture2D(
            GLFramebufferTarget.FRAMEBUFFER,
            GLFramebufferAttachment.COLOR_ATTACHMENT0,
            GLTextureTarget.TEXTURE_2D,
            GLTexture(0, 0, 0)
        )
        expect(defaultCtx.checkFramebufferStatus(GLFramebufferTarget.DRAW_FRAMEBUFFER))
            .toEqual(GLFramebufferStatus.INCOMPLETE_MISSING_ATTACHMENT)
        defaultCtx.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, null)
        expect(defaultCtx.checkFramebufferStatus(GLFramebufferTarget.DRAW_FRAMEBUFFER))
            .toEqual(GLFramebufferStatus.COMPLETE)

        // Hardware delegate with depth attachment failure fallback + attachShader/linkProgram
        val fakeHw = Wave8FakeHardwareGlContext(rejectDepthAttachment = true)
        val hwCtx = AlienOffscreenGlContext(
            config = GLContextAttributes(depth = true, stencil = true),
            initialWidth = 8,
            initialHeight = 8,
            hardwareDelegate = fakeHw
        )
        val hwProg = hwCtx.createProgram()
        val hwVs = hwCtx.createShader(ShaderType.VERTEX, "void main(){ gl_Position = vec4(0.0); }")
        val hwFs = hwCtx.createShader(ShaderType.FRAGMENT, "void main(){}")
        hwCtx.attachShader(hwProg, hwVs)
        hwCtx.attachShader(hwProg, hwFs)
        expect(hwCtx.linkProgram(hwProg).linkStatus.success).toBe(true)
        expect(hwCtx.readDefaultFramebufferRgba().size).toEqual(8 * 8 * 4)
        expect(fakeHw.deletedTextureCount > 0).toBe(true)
    }

    it("covers AlienOffscreenGlContext texParameteri filters/wraps, blend factors, front-cull, scissor, and triangle strip") {
        val ctx = AlienOffscreenGlContext(
            config = GLContextAttributes(version = GLContextVersion.ES_3_0, depth = true, stencil = true),
            initialWidth = 24,
            initialHeight = 24
        )
        val tex = ctx.createTexture()
        ctx.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        ctx.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 2, 2, ByteArray(16) { -1 })

        ctx.texParameteri(GLTextureTarget.TEXTURE_2D, AlienOffscreenGlContext.GL_TEXTURE_MIN_FILTER, AlienOffscreenGlContext.GL_LINEAR)
        ctx.texParameteri(GLTextureTarget.TEXTURE_2D, AlienOffscreenGlContext.GL_TEXTURE_MIN_FILTER, AlienOffscreenGlContext.GL_NEAREST_MIPMAP_NEAREST)
        ctx.texParameteri(GLTextureTarget.TEXTURE_2D, AlienOffscreenGlContext.GL_TEXTURE_MIN_FILTER, AlienOffscreenGlContext.GL_LINEAR_MIPMAP_NEAREST)
        ctx.texParameteri(GLTextureTarget.TEXTURE_2D, AlienOffscreenGlContext.GL_TEXTURE_MIN_FILTER, AlienOffscreenGlContext.GL_NEAREST_MIPMAP_LINEAR)
        ctx.texParameteri(GLTextureTarget.TEXTURE_2D, AlienOffscreenGlContext.GL_TEXTURE_MAG_FILTER, AlienOffscreenGlContext.GL_LINEAR)
        ctx.texParameteri(GLTextureTarget.TEXTURE_2D, AlienOffscreenGlContext.GL_TEXTURE_WRAP_S, AlienOffscreenGlContext.GL_REPEAT)
        ctx.texParameteri(GLTextureTarget.TEXTURE_2D, AlienOffscreenGlContext.GL_TEXTURE_WRAP_T, AlienOffscreenGlContext.GL_REPEAT)
        expect(expectThrows { ctx.texParameteri(GLTextureTarget.TEXTURE_2D, 0xFFFF, 0) }).toBe(true)
        expect(expectThrows { ctx.texParameteri(GLTextureTarget.TEXTURE_2D, AlienOffscreenGlContext.GL_TEXTURE_MIN_FILTER, 0xFFFF) }).toBe(true)
        expect(expectThrows { ctx.texParameteri(GLTextureTarget.TEXTURE_2D, AlienOffscreenGlContext.GL_TEXTURE_WRAP_S, 0xFFFF) }).toBe(true)

        val vs = ctx.createShader(
            ShaderType.VERTEX,
            """
            #version 300 es
            layout(location = 0) in vec4 aPos;
            layout(location = 1) in vec2 aIntAttr;
            layout(location = 2) in vec2 aUintAttr;
            layout(location = 3) in float aHalfAttr;
            out vec2 vData;
            void main() {
                vData = aIntAttr + aUintAttr + vec2(aHalfAttr);
                gl_Position = aPos;
            }
            """.trimIndent()
        )
        val fs = ctx.createShader(
            ShaderType.FRAGMENT,
            """
            #version 300 es
            precision mediump float;
            uniform sampler2D uSampler;
            uniform sampler2D uUnboundSampler;
            uniform int uUnsetInt;
            uniform mat3 uUnsetMat3;
            uniform mat4 uUnsetMat4;
            in vec2 vData;
            in float vExtraOnlyInFs;
            out vec4 fragColor;
            void main() {
                vec4 emptySample = texture(uUnboundSampler, vec2(0.5, 0.5));
                vec4 directUnit = texture(0, vec2(0.5, 0.5));
                vec2 sz = textureSize(uSampler, 0);
                fragColor = vec4(
                    clamp(emptySample.r + directUnit.r + sz.x * 0.01 + float(uUnsetInt) + uUnsetMat3[0].x * 0.0 + uUnsetMat4[0].x * 0.0 + vExtraOnlyInFs * 0.0 + vData.x * 0.0, 0.0, 1.0),
                    0.5,
                    0.25,
                    0.8
                );
            }
            """.trimIndent()
        )
        expect(vs.compileStatus.success).toBe(true)
        expect(fs.compileStatus.success).toBe(true)
        val prog = ctx.createProgram(vs, fs)
        expect(prog.linkStatus.success).toBe(true)
        ctx.useProgram(prog)
        ctx.getUniformLocation(prog, "uSampler")?.let { ctx.uniform1i(it, 0) }
        ctx.getUniformLocation(prog, "uUnboundSampler")?.let { ctx.uniform1i(it, 3) }

        // 4 vertices forming a TRIANGLE_STRIP covering the whole viewport (triggers odd i % 2 != 0 path)
        val posBuf = ctx.createBuffer()
        ctx.bindBuffer(GLBufferTarget.ARRAY_BUFFER, posBuf)
        ctx.bufferData(
            GLBufferTarget.ARRAY_BUFFER,
            floatArrayOf(
                -1f, -1f, 0f, 1f,
                 1f, -1f, 0f, 1f,
                -1f,  1f, 0f, 1f,
                 1f,  1f, 0f, 1f
            ),
            GLBufferUsage.STATIC_DRAW
        )
        ctx.enableVertexAttribArray(0)
        ctx.vertexAttribPointer(GLVertexAttribLayout(0, 4, GLDataType.FLOAT))

        val intBuf = ctx.createBuffer()
        ctx.bindBuffer(GLBufferTarget.ARRAY_BUFFER, intBuf)
        ctx.bufferData(GLBufferTarget.ARRAY_BUFFER, intArrayOf(100, -100, 200, 300, 400, 500, 600, 700), GLBufferUsage.STATIC_DRAW)
        ctx.enableVertexAttribArray(1)
        ctx.vertexAttribPointer(GLVertexAttribLayout(1, 2, GLDataType.INT, normalized = true))

        val uintBuf = ctx.createBuffer()
        ctx.bindBuffer(GLBufferTarget.ARRAY_BUFFER, uintBuf)
        ctx.bufferData(GLBufferTarget.ARRAY_BUFFER, intArrayOf(10, 20, 30, 40, 50, 60, 70, 80), GLBufferUsage.STATIC_DRAW)
        ctx.enableVertexAttribArray(2)
        ctx.vertexAttribPointer(GLVertexAttribLayout(2, 2, GLDataType.UNSIGNED_INT, normalized = true))

        // Subnormal half-float values (0x0001 and 0x0200)
        val halfBuf = ctx.createBuffer()
        ctx.bindBuffer(GLBufferTarget.ARRAY_BUFFER, halfBuf)
        ctx.bufferData(GLBufferTarget.ARRAY_BUFFER, shortArrayOf(0x0001, 0x0200, 0x0001, 0x0200), GLBufferUsage.STATIC_DRAW)
        ctx.enableVertexAttribArray(3)
        ctx.vertexAttribPointer(GLVertexAttribLayout(3, 1, GLDataType.HALF_FLOAT))

        // Scissor smaller than viewport so py < scY0 and py >= scY1 branches execute
        ctx.enable(GLCapability.SCISSOR_TEST)
        ctx.scissor(4, 4, 16, 16)
        ctx.enable(GLCapability.BLEND)
        ctx.blendColor(0.25f, 0.5f, 0.75f, 0.5f)

        val factorPairs = listOf(
            GLBlendFactor.ONE_MINUS_SRC_COLOR to GLBlendFactor.DST_COLOR,
            GLBlendFactor.DST_ALPHA to GLBlendFactor.ONE_MINUS_DST_ALPHA,
            GLBlendFactor.CONSTANT_COLOR to GLBlendFactor.ONE_MINUS_CONSTANT_COLOR,
            GLBlendFactor.CONSTANT_ALPHA to GLBlendFactor.ONE_MINUS_CONSTANT_ALPHA,
            GLBlendFactor.SRC_ALPHA_SATURATE to GLBlendFactor.ONE
        )
        for ((sf, df) in factorPairs) {
            ctx.blendFunc(sf, df)
            ctx.drawArrays(GLPrimitive.TRIANGLE_STRIP, 0, 4)
        }

        // Unnormalized INT / UNSIGNED_INT vertex types + CULL_FACE FRONT
        ctx.bindBuffer(GLBufferTarget.ARRAY_BUFFER, intBuf)
        ctx.vertexAttribPointer(GLVertexAttribLayout(1, 2, GLDataType.INT, normalized = false))
        ctx.bindBuffer(GLBufferTarget.ARRAY_BUFFER, uintBuf)
        ctx.vertexAttribPointer(GLVertexAttribLayout(2, 2, GLDataType.UNSIGNED_INT, normalized = false))
        ctx.enable(GLCapability.CULL_FACE)
        ctx.cullFace(GLFaceSide.FRONT)
        ctx.drawArrays(GLPrimitive.TRIANGLE_STRIP, 0, 4)
        ctx.disable(GLCapability.CULL_FACE)
        ctx.disable(GLCapability.SCISSOR_TEST)

        // Zero w vertex -> invW == 0 path
        ctx.bindBuffer(GLBufferTarget.ARRAY_BUFFER, posBuf)
        ctx.bufferData(
            GLBufferTarget.ARRAY_BUFFER,
            floatArrayOf(
                -1f, -1f, 0f, 0f,
                 1f, -1f, 0f, 0f,
                 0f,  1f, 0f, 0f
            ),
            GLBufferUsage.STATIC_DRAW
        )
        ctx.drawArrays(GLPrimitive.TRIANGLES, 0, 3)
        expect(ctx.readPixels(0, 0, 24, 24, GLReadFormat.RGBA8).size).toEqual(24 * 24 * 4)
    }

    it("covers GLSL parser preprocessor comments, #define, structs, arrays, matrix constructors, operators, and discard") {
        val ctx = AlienOffscreenGlContext(initialWidth = 16, initialHeight = 16)
        val vs = ctx.createShader(
            ShaderType.VERTEX,
            """
            #version 300 es
            layout(location = 0) in vec2 aPos;
            void main() {
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
            """.trimIndent()
        )
        val fs = ctx.createShader(
            ShaderType.FRAGMENT,
            """
            #version 300 es
            #define BASE_BIAS 1e-2
            /* block comment ignored */
            // line comment ignored
            precision mediump float;
            ;
            struct Light { vec3 dir; float power; };
            layout(binding = customBind) uniform ExtraBlock { float blkVal; };
            float gA, gB;
            float gArr[3];
            out vec4 fragColor;

            float helperArr(float p[2]) {
                return p[0];
            }

            void main() {
                ;
                const float cLocal = +0.5;
                float uninitF;
                mat3 m3u;
                mat4 m4u;
                mat3 m3FromM4 = mat3(m4u);
                mat4 m4FromM3 = mat4(m3u);
                mat3 m3FromCols = mat3(vec3(1.0, 0.0, 0.0), vec3(0.0, 1.0, 0.0), vec3(0.0, 0.0, 1.0));
                mat3 negM3 = -m3FromCols;
                m3u[0] = vec3(1.0, 0.0, 0.0);
                float localArr[2];
                vec3 coerced = 1.0;
                vec4 v4 = vec4(0.1, 0.2, 0.3, 0.4);
                v4[1] = 0.5;
                float x = cLocal + BASE_BIAS + 1E+0;
                ++x;
                --x;
                x--;
                float divRes = x / 2.0;
                float unknownSwiz = v4.k;
                float dots = dot(1.0, 2.0) + dot(v4, v4);
                bool b = (0.0 > 1.0) || (2.0 >= 2.0);
                bool b2 = (1.0 <= 2.0) && (1.0 != 2.0);
                if (false) {
                    x = 0.0;
                } else {
                    x = 0.25;
                }
                if (gl_FragCoord.x < -1.0) {
                    discard;
                }
                fragColor = vec4(
                    clamp(divRes + x + unknownSwiz * 0.0 + dots * 0.01 + coerced.x * 0.0 + negM3[0].x * 0.0 + m3FromM4[0].x * 0.0 + m4FromM3[0].x * 0.0 + m3u[0].x * 0.0 + uninitF + gA + gB + gArr[0] + localArr[0], 0.0, 1.0),
                    b ? 0.5 : 0.1,
                    b2 ? 0.6 : 0.2,
                    1.0
                );
            }
            """.trimIndent()
        )
        expect(vs.compileStatus.success).toBe(true)
        expect(fs.compileStatus.success).toBe(true)
        val prog = ctx.createProgram(vs, fs)
        expect(prog.linkStatus.success).toBe(true)
        ctx.useProgram(prog)

        val vbo = ctx.createBuffer()
        ctx.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
        ctx.bufferData(
            GLBufferTarget.ARRAY_BUFFER,
            floatArrayOf(-1f, -1f, 1f, -1f, 0f, 1f),
            GLBufferUsage.STATIC_DRAW
        )
        ctx.enableVertexAttribArray(0)
        ctx.vertexAttribPointer(GLVertexAttribLayout(0, 2, GLDataType.FLOAT))
        ctx.drawArrays(GLPrimitive.TRIANGLES, 0, 3)

        // Syntax error paths in parser
        val badTokenShader = ctx.createShader(ShaderType.FRAGMENT, "#version 300 es\n@")
        expect(badTokenShader.compileStatus.success).toBe(false)
        val badTypeIdent = ctx.createShader(ShaderType.FRAGMENT, "#version 300 es\nfloat 123;")
        expect(badTypeIdent.compileStatus.success).toBe(false)
        val badExprTok = ctx.createShader(ShaderType.FRAGMENT, "#version 300 es\nvoid main(){ float x = ; }")
        expect(badExprTok.compileStatus.success).toBe(false)
    }

    it("covers Canvas3DAlienImpl hardware provider branch, aspectRatio height-driven measure, Vulkan sync, present, and VBlank") {
        val fakeHw = Wave8FakeHardwareGlContext()
        Canvas3DRegistry.registerProvider(
            supportDetector = { backend -> GpuBackendSupport(backend, hardwareAvailable = true, softwareAvailable = true) },
            canvas3DFactory = { canvas, accel -> Canvas3DAlienImpl(canvas, accel) },
            renderContextFactory = { backend, accel, cfg, w, h ->
                when (backend) {
                    GpuBackendType.OPENGL_ES -> fakeHw
                    GpuBackendType.VULKAN -> DesktopVKContextImpl(
                        config = cfg.vulkan,
                        initialWidth = w,
                        initialHeight = h,
                        contextInfo = VKContextInfo(
                            backend = VKBackendKind.VULKAN_NATIVE,
                            apiVersion = cfg.vulkan.apiVersion,
                            deviceName = "Wave8FakeVK",
                            deviceType = VKDeviceType.CPU,
                            acceleration = accel
                        )
                    )
                }
            }
        )

        // HARDWARE policy resolves fakeHw via Canvas3DRegistry
        val glCanvas = Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
            width = 20,
            height = 10
        )
        val glImpl = Canvas3DAlienImpl(glCanvas, activeAcceleration = GpuAcceleration.HARDWARE)
        expect(glImpl.getRenderingContext()).toBeNotNull()

        // Measure with heightCss + aspectRatio and widthCss == null
        val measured = glImpl.node.customMeasure!!.invoke(
            400,
            400,
            AlienResolvedVisualStyle(
                heightCss = "50px",
                aspectRatio = 2.0f,
                borderRadiusPercent = 10f
            )
        )
        expect(measured.width).toEqual(100)
        expect(measured.height).toEqual(50)

        // Present with default argument + applyComponentStyle
        val imgBuf = glImpl.present()
        expect(imgBuf.width).toEqual(20)
        glImpl.applyComponentStyle(ComponentStyle().apply {
            width = CssLength.px(24)
            height = CssLength.px(12)
        })
        expect(glImpl.getSurfaceWidth()).toEqual(24)
        expect(glImpl.getSurfaceHeight()).toEqual(12)

        // Vulkan backend path + paintCanvas caching via AlienRenderSession
        val session = AlienRenderSession(
            hostFactory = Wave8CanvasHostNativeFactory(),
            initialWidth = 64,
            initialHeight = 64,
            offscreenOnly = true
        )
        val vkCanvas = Canvas3D(
            backend = GpuBackendType.VULKAN,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
            width = 16,
            height = 12
        ).apply {
            style.borderRadius = CssCornerRadii.px(4)
        }
        val vkImpl = Canvas3DAlienImpl(vkCanvas, activeAcceleration = GpuAcceleration.HARDWARE, session = session)
        session.rootNode.addChild(vkImpl.node)
        val frame1 = session.renderFrameToBuffer(0f)
        expect(frame1.width).toEqual(64)
        // Second render hits existing Vulkan cached presentedBuffer branch
        vkImpl.node.invalidateBounds()
        val frame2 = session.renderFrameToBuffer(16f)
        expect(frame2.height).toEqual(64)

        // VBlank loop with non-offscreenOnly (null session)
        val standaloneVk = Canvas3DAlienImpl(vkCanvas, activeAcceleration = GpuAcceleration.HARDWARE)
        var vblankTicks = 0
        standaloneVk.setVBlankLoopActive(true) { vblankTicks++ }
        standaloneVk.requestSingleRender()
        expect(vblankTicks).toEqual(1)
        standaloneVk.setVBlankLoopActive(false) {}
        standaloneVk.dispose()
        vkImpl.dispose()
        glImpl.dispose()
    }
}
