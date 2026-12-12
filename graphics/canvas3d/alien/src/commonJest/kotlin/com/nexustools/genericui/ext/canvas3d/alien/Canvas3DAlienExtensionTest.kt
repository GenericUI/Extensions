package com.nexustools.genericui.ext.canvas3d.alien

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.Canvas3DConfig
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
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.alien.AlienFactory
import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.ext.alien.impl.AlienImpl
import com.nexustools.genericui.ext.alien.impl.ContainerAlienImpl
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.canvas3d.ScrollCanvas3D
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.nativeimpl.action.StyledButtonNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.StyledContainerNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.css.CssAspectRatio
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class TestHostNativeFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "test-host-os"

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
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> =
        delegate.createStyledContainer(classPrefix, tagName)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> =
        delegate.createStyledComponent(classPrefix, tagName)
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
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> =
        delegate.createStyledButton(classPrefix)
    override fun createDropdown() = delegate.createDropdown()
    override fun createTextInput(multiline: Boolean) = delegate.createTextInput(multiline)
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String) =
        delegate.createStyledTextInput(multiline, classPrefix)
    override fun createSelect() = delegate.createSelect()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean) =
        delegate.createCheckbox(switchStyle, radioStyle)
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
private class MockHardwareGlContext(
    width: Int,
    height: Int
) : GLContext {
    override val contextInfo: GLContextInfo = GLContextInfo(
        backend = GLBackendKind.ANGLE_D3D11,
        version = GLContextVersion.ES_3_0,
        shadingLanguage = GLShadingLanguage.GLSL_ES_300,
        acceleration = GpuAcceleration.HARDWARE,
        renderer = "Mock Hardware GL Driver",
        vendor = "Test"
    )

    var createdFbos: Int = 0
        private set
    var attachedFboColor: Boolean = false
        private set
    var attachedFboDepth: Boolean = false
        private set
    var lastReadFboId: Int? = null
        private set
    var boundDrawFboId: Int? = null
        private set

    private val texPixels = mutableMapOf<Int, ByteArray>()
    private val texSizes = mutableMapOf<Int, Pair<Int, Int>>()
    private val fboColorTex = mutableMapOf<Int, Int>()
    private var nextId = 1
    private var boundTexId: Int? = null
    private var boundReadFboId: Int? = null
    private var clearRgba = byteArrayOf(0, 0, 0, -1)

    override fun viewport(x: Int, y: Int, width: Int, height: Int) {}
    override fun scissor(x: Int, y: Int, width: Int, height: Int) {}
    override fun clearColor(r: Float, g: Float, b: Float, a: Float) {
        clearRgba = byteArrayOf(
            (r * 255f).toInt().coerceIn(0, 255).toByte(),
            (g * 255f).toInt().coerceIn(0, 255).toByte(),
            (b * 255f).toInt().coerceIn(0, 255).toByte(),
            (a * 255f).toInt().coerceIn(0, 255).toByte()
        )
    }
    override fun clearDepth(depth: Float) {}
    override fun clearStencil(stencil: Int) {}
    override fun clear(buffers: Set<GLClearBuffer>) {
        if (GLClearBuffer.COLOR !in buffers) return
        val texId = boundDrawFboId?.let { fboColorTex[it] } ?: return
        val px = texPixels[texId] ?: return
        var i = 0
        while (i + 3 < px.size) {
            px[i] = clearRgba[0]
            px[i + 1] = clearRgba[1]
            px[i + 2] = clearRgba[2]
            px[i + 3] = clearRgba[3]
            i += 4
        }
    }
    override fun enable(capability: GLCapability) {}
    override fun disable(capability: GLCapability) {}
    override fun blendFunc(sfactor: GLBlendFactor, dfactor: GLBlendFactor) {}
    override fun blendFuncSeparate(srcRGB: GLBlendFactor, dstRGB: GLBlendFactor, srcAlpha: GLBlendFactor, dstAlpha: GLBlendFactor) {}
    override fun blendEquation(mode: GLBlendEquation) {}
    override fun depthFunc(func: GLCompareFunction) {}
    override fun depthMask(flag: Boolean) {}
    override fun cullFace(mode: GLFaceSide) {}
    override fun frontFace(mode: GLWinding) {}
    override fun createShader(type: ShaderType, source: String): GLShader =
        GLShader(nextId++, type, GLCompileStatus(true))
    override fun deleteShader(shader: GLShader) {}
    override fun createProgram(vertexShader: GLShader, fragmentShader: GLShader): GLProgram =
        GLProgram(nextId++, GLCompileStatus(true))
    override fun useProgram(program: GLProgram?) {}
    override fun deleteProgram(program: GLProgram) {}
    override fun getAttribLocation(program: GLProgram, name: String): Int = 0
    override fun getUniformLocation(program: GLProgram, name: String): GLUniformLocation =
        GLUniformLocation(nextId++, name)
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
    override fun bindTexture(target: GLTextureTarget, texture: GLTexture?) { boundTexId = texture?.id }
    override fun activeTexture(unit: Int) {}
    override fun texImage2D(target: GLTextureTarget, level: Int, format: GLTextureFormat, width: Int, height: Int, bytes: ByteArray?) {
        val id = boundTexId ?: return
        texSizes[id] = width to height
        texPixels[id] = ByteArray(width * height * 4)
    }
    override fun texParameters(target: GLTextureTarget, params: GLTextureParameters) {}
    override fun generateMipmap(target: GLTextureTarget) {}
    override fun deleteTexture(texture: GLTexture) { texPixels.remove(texture.id) }
    override fun createFramebuffer(): GLFramebuffer {
        createdFbos++
        return GLFramebuffer(nextId++)
    }
    override fun bindFramebuffer(target: GLFramebufferTarget, framebuffer: GLFramebuffer?) {
        when (target) {
            GLFramebufferTarget.FRAMEBUFFER -> {
                boundDrawFboId = framebuffer?.id
                boundReadFboId = framebuffer?.id
            }
            GLFramebufferTarget.DRAW_FRAMEBUFFER -> boundDrawFboId = framebuffer?.id
            GLFramebufferTarget.READ_FRAMEBUFFER -> boundReadFboId = framebuffer?.id
        }
    }
    override fun framebufferTexture2D(
        target: GLFramebufferTarget,
        attachment: GLFramebufferAttachment,
        textarget: GLTextureTarget,
        texture: GLTexture,
        level: Int
    ) {
        val fboId = boundDrawFboId ?: return
        if (attachment == GLFramebufferAttachment.COLOR_ATTACHMENT0) {
            fboColorTex[fboId] = texture.id
            attachedFboColor = true
        } else {
            attachedFboDepth = true
        }
    }
    override fun checkFramebufferStatus(target: GLFramebufferTarget): GLFramebufferStatus =
        GLFramebufferStatus.COMPLETE
    override fun deleteFramebuffer(framebuffer: GLFramebuffer) { fboColorTex.remove(framebuffer.id) }
    override fun drawArrays(mode: GLPrimitive, first: Int, count: Int) {}
    override fun drawElements(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int) {}
    override fun drawArraysInstanced(mode: GLPrimitive, first: Int, count: Int, instanceCount: Int) {}
    override fun drawElementsInstanced(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int, instanceCount: Int) {}
    override fun readPixels(x: Int, y: Int, width: Int, height: Int, format: GLReadFormat): ByteArray {
        lastReadFboId = boundReadFboId
        val texId = boundReadFboId?.let { fboColorTex[it] } ?: return ByteArray(width * height * 4)
        return texPixels[texId]?.copyOf() ?: ByteArray(width * height * 4)
    }
    override fun finish() {}
    override fun flush() {}
}

@JestSuite
val canvas3DAlienExtensionSuite: JestSuiteNode = jestSuite("Canvas3DAlienExtensionTest") {
    lateinit var hostFactory: TestHostNativeFactory

    beforeEach {

        AlienExtension.clearAlienExtensionImplsForTests()
        Canvas3DRegistry.resetForTesting()
        hostFactory = TestHostNativeFactory()
        GenericUI.initialize(hostFactory, "Canvas3DAlienTestApp")

    }

    afterEach {

        Canvas3DAlienExtension.unregister()
        AlienExtension.clearAlienExtensionImplsForTests()
        Canvas3DRegistry.resetForTesting()

    }


    it("testCanvas3DUnderAlienFactoryResolvesToCanvas3DAlienImplAndUnregistersCleanly") {

        Canvas3DAlienExtension.register()
        Canvas3DAlienExtension.register()

        val session = AlienRenderSession(
            hostFactory = hostFactory,
            initialWidth = 400,
            initialHeight = 300,
            offscreenOnly = true
        )

        val directCanvas = object : Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY,
            width = 160,
            height = 120
        ) {
            override fun resolveActiveFactory(): NativeFactory = session.alienFactory
        }
        directCanvas.ensureNativeImpl()
        val impl = (directCanvas.nativeImpl).also { expect(it is Canvas3DAlienImpl).toBe(true) } as Canvas3DAlienImpl
        expect(impl.node.tagName).toEqual("canvas")
        expect(impl.getSurfaceWidth()).toEqual(160)
        expect(impl.getSurfaceHeight()).toEqual(120)

        // Verify parent Container propagation under AlienFactory also resolves Canvas3D -> Canvas3DAlienImpl
        val parentContainer = object : Container("row") {
            override fun resolveActiveFactory(): NativeFactory = session.alienFactory
        }
        val nestedCanvas = Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
            width = 96,
            height = 64
        )
        parentContainer.addChild(nestedCanvas)
        parentContainer.ensureNativeImpl()
        expect(nestedCanvas.nativeImpl is Canvas3DAlienImpl).toBe(true)// Verify ScrollCanvas3D under AlienFactory builds an Alien container & child Canvas3DAlienImpl
        val scrollCanvas = object : ScrollCanvas3D(
            viewportWidth = 100,
            viewportHeight = 80,
            contentWidth = 300,
            contentHeight = 200,
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY
        ) {
            override fun resolveActiveFactory(): NativeFactory = session.alienFactory
        }
        scrollCanvas.ensureNativeImpl()
        expect(scrollCanvas.nativeImpl is ContainerAlienImpl).toBe(true)
        expect(scrollCanvas.viewportCanvas.nativeImpl is Canvas3DAlienImpl).toBe(true)// Verify unregister removes the extension hook
        Canvas3DAlienExtension.unregister()
        Canvas3DRegistry.overrideAllSupportForTesting(hardwareAvailable = false, softwareAvailable = true)
        val afterUnregisterCanvas = Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY
        )
        expect(session.alienFactory.createExtensionNativeImpl(afterUnregisterCanvas)).toBeNull()

    }


    it("testOffscreen3DSceneShadersDepthTestFboReadPixelsAndAlienOffscreenBuffer") {

        Canvas3DAlienExtension.register()
        val width = 128
        val height = 128
        val session = AlienRenderSession(
            hostFactory = hostFactory,
            initialWidth = width,
            initialHeight = height,
            offscreenOnly = true
        )

        val canvas = object : Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
            width = width,
            height = height
        ) {
            override fun resolveActiveFactory(): NativeFactory = session.alienFactory
        }
        canvas.ensureNativeImpl()
        val impl = (canvas.nativeImpl).also { expect(it is Canvas3DAlienImpl).toBe(true) } as Canvas3DAlienImpl
        session.rootNode.addChild(impl.node)

        val gl = (canvas.glContext).also { expect(it is AlienOffscreenGlContext).toBe(true) } as AlienOffscreenGlContext
        // 1. Pass 1: Render-to-texture FBO pass (blue background + solid green inner quad)
        val fboSize = 64
        val fboTex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, fboTex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, fboSize, fboSize, null)
        gl.texParameteri(
            GLTextureTarget.TEXTURE_2D,
            AlienOffscreenGlContext.GL_TEXTURE_MIN_FILTER,
            AlienOffscreenGlContext.GL_NEAREST
        )
        gl.texParameteri(
            GLTextureTarget.TEXTURE_2D,
            AlienOffscreenGlContext.GL_TEXTURE_MAG_FILTER,
            AlienOffscreenGlContext.GL_NEAREST
        )

        val fbo = gl.createFramebuffer()
        gl.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, fbo)
        gl.framebufferTexture2D(
            GLFramebufferTarget.FRAMEBUFFER,
            GLFramebufferAttachment.COLOR_ATTACHMENT0,
            GLTextureTarget.TEXTURE_2D,
            fboTex,
            0
        )
        expect(gl.checkFramebufferStatus(GLFramebufferTarget.FRAMEBUFFER)).toEqual(GLFramebufferStatus.COMPLETE)

        gl.viewport(0, 0, fboSize, fboSize)
        gl.clearColor(0.0f, 0.25f, 0.75f, 1.0f)
        gl.clear(setOf(GLClearBuffer.COLOR, GLClearBuffer.DEPTH))

        val solidVs = gl.createShader(
            ShaderType.VERTEX,
            """
            #version 300 es
            layout(location = 0) in vec3 aPosition;
            layout(location = 1) in vec4 aColor;
            uniform mat4 uTransform;
            out vec4 vColor;
            void main() {
                gl_Position = uTransform * vec4(aPosition, 1.0);
                vColor = aColor;
            }
            """.trimIndent()
        )
        val solidFs = gl.createShader(
            ShaderType.FRAGMENT,
            """
            #version 300 es
            precision mediump float;
            in vec4 vColor;
            out vec4 fragColor;
            void main() {
                fragColor = vColor;
            }
            """.trimIndent()
        )
        expect(solidVs.compileStatus.success).toBe(true)
        expect(solidFs.compileStatus.success).toBe(true)
        val solidProg = gl.createProgram(solidVs, solidFs)
        expect(solidProg.linkStatus.success).toBe(true)

        val identityMat4 = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )

        val fboQuadVertices = floatArrayOf(
            // x, y, z, r, g, b, a
            -0.5f, -0.5f, 0.0f, 0f, 1f, 0f, 1f,
             0.5f, -0.5f, 0.0f, 0f, 1f, 0f, 1f,
             0.5f,  0.5f, 0.0f, 0f, 1f, 0f, 1f,
            -0.5f, -0.5f, 0.0f, 0f, 1f, 0f, 1f,
             0.5f,  0.5f, 0.0f, 0f, 1f, 0f, 1f,
            -0.5f,  0.5f, 0.0f, 0f, 1f, 0f, 1f
        )
        val fboVbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, fboVbo)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, fboQuadVertices, GLBufferUsage.STATIC_DRAW)

        gl.useProgram(solidProg)
        gl.uniformMatrix4fv((gl.getUniformLocation(solidProg, "uTransform")).also { expect(it).toBeNotNull() }!!, false, identityMat4)
        gl.enableVertexAttribArray(0)
        gl.enableVertexAttribArray(1)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 3, GLDataType.FLOAT, false, 28, 0))
        gl.vertexAttribPointer(GLVertexAttribLayout(1, 4, GLDataType.FLOAT, false, 28, 12))
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 6)

        val fboCenter = gl.readPixels(32, 32, 1, 1, GLReadFormat.RGBA8)
        expect((fboCenter[1].toInt() and 0xFF) >= 245).toBe(true)
        val fboCorner = gl.readPixels(2, 2, 1, 1, GLReadFormat.RGBA8)
        expect((fboCorner[2].toInt() and 0xFF) >= 180).toBe(true)

        // 2. Pass 2: Bind default framebuffer, sample FBO texture onto back quad, then draw depth-tested 3D triangles
        gl.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, null)
        gl.viewport(0, 0, width, height)
        gl.clearColor(0.8f, 0.4f, 0.0f, 1.0f)
        gl.clearDepth(1.0f)
        gl.clear(setOf(GLClearBuffer.COLOR, GLClearBuffer.DEPTH))
        gl.enable(GLCapability.DEPTH_TEST)
        gl.depthFunc(GLCompareFunction.LESS)

        val texVs = gl.createShader(
            ShaderType.VERTEX,
            """
            #version 300 es
            layout(location = 0) in vec3 aPosition;
            layout(location = 1) in vec2 aUv;
            out vec2 vUv;
            void main() {
                gl_Position = vec4(aPosition, 1.0);
                vUv = aUv;
            }
            """.trimIndent()
        )
        val texFs = gl.createShader(
            ShaderType.FRAGMENT,
            """
            #version 300 es
            precision mediump float;
            uniform sampler2D uTex;
            in vec2 vUv;
            out vec4 fragColor;
            void main() {
                fragColor = texture(uTex, vUv);
            }
            """.trimIndent()
        )
        val texProg = gl.createProgram(texVs, texFs)
        expect(texProg.linkStatus.success).toBe(true)

        val texturedQuad = floatArrayOf(
            // Covers [-0.9..+0.9] at z = +0.6 (far back layer)
            -0.9f, -0.9f, 0.6f, 0f, 0f,
             0.9f, -0.9f, 0.6f, 1f, 0f,
             0.9f,  0.9f, 0.6f, 1f, 1f,
            -0.9f, -0.9f, 0.6f, 0f, 0f,
             0.9f,  0.9f, 0.6f, 1f, 1f,
            -0.9f,  0.9f, 0.6f, 0f, 1f
        )
        val quadVbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, quadVbo)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, texturedQuad, GLBufferUsage.STATIC_DRAW)

        gl.useProgram(texProg)
        gl.activeTexture(0)
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, fboTex)
        gl.uniform1i((gl.getUniformLocation(texProg, "uTex")).also { expect(it).toBeNotNull() }!!, 0)
        gl.enableVertexAttribArray(0)
        gl.enableVertexAttribArray(1)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 3, GLDataType.FLOAT, false, 20, 0))
        gl.vertexAttribPointer(GLVertexAttribLayout(1, 2, GLDataType.FLOAT, false, 20, 12))
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 6)

        // Draw closer RED triangle (z = -0.5) first, then farther BLUE triangle (z = +0.2) second ->
        // depth test MUST preserve RED in overlap and draw BLUE below it over the FBO quad!
        val depthTriangles = floatArrayOf(
            // Triangle A: near RED at z = -0.5
            -0.4f, -0.4f, -0.5f, 1f, 0f, 0f, 1f,
             0.4f, -0.4f, -0.5f, 1f, 0f, 0f, 1f,
             0.0f,  0.5f, -0.5f, 1f, 0f, 0f, 1f,
            // Triangle B: far BLUE at z = +0.2
            -0.5f,  0.0f,  0.2f, 0f, 0f, 1f, 1f,
             0.5f,  0.0f,  0.2f, 0f, 0f, 1f, 1f,
             0.0f, -0.6f,  0.2f, 0f, 0f, 1f, 1f
        )
        val triVbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, triVbo)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, depthTriangles, GLBufferUsage.STATIC_DRAW)

        gl.useProgram(solidProg)
        gl.uniformMatrix4fv((gl.getUniformLocation(solidProg, "uTransform")).also { expect(it).toBeNotNull() }!!, false, identityMat4)
        gl.enableVertexAttribArray(0)
        gl.enableVertexAttribArray(1)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 3, GLDataType.FLOAT, false, 28, 0))
        gl.vertexAttribPointer(GLVertexAttribLayout(1, 4, GLDataType.FLOAT, false, 28, 12))
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 6)

        val glRgba = gl.readPixels(0, 0, width, height, GLReadFormat.RGBA8)
        impl.swapBuffers()
        val offscreenBuf = session.renderFrameToBuffer(0f)

        fun assertPixel(
            x: Int,
            y: Int,
            desc: String,
            check: (r: Int, g: Int, b: Int, a: Int) -> Boolean
        ) {
            val idx = (y * width + x) * 4
            val gr = glRgba[idx].toInt() and 0xFF
            val gg = glRgba[idx + 1].toInt() and 0xFF
            val gb = glRgba[idx + 2].toInt() and 0xFF
            val ga = glRgba[idx + 3].toInt() and 0xFF
            expect(check(gr, gg, gb, ga)).toBe(true)

            val composedPixel = offscreenBuf.getPixel(x, y)
            expect(check(composedPixel.r, composedPixel.g, composedPixel.b, composedPixel.a)).toBe(true)
        }

        // Border (2, 2): untouched clearColor orange (204, 102, 0, 255)
        assertPixel(2, 2, "clearColor border") { r, g, b, a -> r in 198..210 && g in 96..108 && b <= 5 && a == 255 }
        // FBO quad corner (14, 14): Pass 1 FBO clear color blue (0, 64, 191, 255)
        assertPixel(14, 14, "FBO outer clear blue") { r, g, b, a -> r <= 10 && g in 55..75 && b in 180..205 && a == 255 }
        // FBO quad green region (40, 54): Pass 1 FBO drawn green quad (0, 255, 0, 255)
        assertPixel(40, 54, "FBO rendered green quad") { r, g, b, a -> r <= 10 && g >= 245 && b <= 10 && a == 255 }
        // Depth test overlap (64, 70): Near RED triangle (z=-0.5) must beat later-drawn BLUE (z=+0.2)
        assertPixel(64, 70, "depth-tested near RED triangle") { r, g, b, a -> r >= 245 && g <= 10 && b <= 10 && a == 255 }
        // Non-overlapping lower part of BLUE triangle (64, 96): BLUE (z=+0.2) must beat FBO quad (z=+0.6)
        assertPixel(64, 96, "far BLUE triangle over FBO quad") { r, g, b, a -> r <= 10 && g <= 10 && b >= 245 && a == 255 }

    }


    it("testHardwareDelegateFboReadbackAndWebGlPipelineFeatures") {

        Canvas3DAlienExtension.register()
        Canvas3DRegistry.overrideSupportForTesting(
            GpuBackendType.OPENGL_ES,
            GpuBackendSupport(GpuBackendType.OPENGL_ES, hardwareAvailable = true, softwareAvailable = true)
        )

        val hwCanvas = Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_ONLY,
            width = 32,
            height = 32
        )
        val mockHwGl = MockHardwareGlContext(32, 32)
        val hwImpl = Canvas3DAlienImpl(
            component = hwCanvas,
            activeAcceleration = GpuAcceleration.HARDWARE,
            session = null,
            hardwareGlDelegate = mockHwGl
        )

        val alienGl = (hwImpl.glContext).also { expect(it is AlienOffscreenGlContext).toBe(true) } as AlienOffscreenGlContext
        alienGl.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, null)
        alienGl.clearColor(0.2f, 0.8f, 0.4f, 1.0f)
        alienGl.clear(setOf(GLClearBuffer.COLOR))
        val hwBytes = hwImpl.captureFrameToRgba()

        expect(mockHwGl.createdFbos >= 1).toBe(true)
        expect(mockHwGl.attachedFboColor).toBe(true)
        expect(mockHwGl.lastReadFboId).toBeNotNull()
        expect(hwBytes[1].toInt() and 0xFF).toEqual(204)

        // Verify WebGL extras (VAO, bufferSubData, drawElements, CULL_FACE, BLEND, SCISSOR_TEST, measure & JPEG)
        val session = AlienRenderSession(hostFactory = hostFactory, initialWidth = 100, initialHeight = 80, offscreenOnly = true)
        val swCanvas = object : Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY,
            width = 64,
            height = 64
        ) {
            override fun resolveActiveFactory(): NativeFactory = session.alienFactory
        }
        swCanvas.ensureNativeImpl()
        val swImpl = (swCanvas.nativeImpl).also { expect(it is Canvas3DAlienImpl).toBe(true) } as Canvas3DAlienImpl
        // Default HTML canvas 300x150 fallback when width / height cleared to null
        swCanvas.style.width = null
        swCanvas.style.height = null
        expect(swImpl.node.customMeasure!!(1000, 1000, swImpl.node.resolveVisualStyle())).toEqual(Size(300, 150))
        swCanvas.style.width = CssLength.px(64)
        swCanvas.style.height = CssLength.px(64)
        expect(Size(swImpl.getSurfaceWidth(), swImpl.getSurfaceHeight())).toEqual(Size(64, 64))

        swImpl.setPointerEventsPassThrough(true)
        expect(swImpl.node.resolveVisualStyle().pointerEventsEnabled).toBe(false)
        swImpl.setPointerEventsPassThrough(false)
        expect(swImpl.node.resolveVisualStyle().pointerEventsEnabled).toBe(true)

        val gl = (swCanvas.glContext).also { expect(it is AlienOffscreenGlContext).toBe(true) } as AlienOffscreenGlContext
        gl.viewport(0, 0, 64, 64)
        gl.clearColor(0f, 0f, 0f, 1f)
        gl.clear(setOf(GLClearBuffer.COLOR, GLClearBuffer.DEPTH))

        val vs = gl.createShader(ShaderType.VERTEX).also {
            gl.shaderSource(
                it,
                """
                #version 100
                attribute vec2 aPos;
                void main() { gl_Position = vec4(aPos, 0.0, 1.0); }
                """.trimIndent()
            )
            expect(gl.compileShader(it).compileStatus.success).toBe(true)
        }
        val fs = gl.createShader(ShaderType.FRAGMENT).also {
            gl.shaderSource(
                it,
                """
                #version 100
                precision mediump float;
                uniform vec4 uColor;
                void main() { gl_FragColor = uColor; }
                """.trimIndent()
            )
            expect(gl.compileShader(it).compileStatus.success).toBe(true)
        }
        val prog = gl.createProgram().also {
            gl.attachShader(it, vs)
            gl.attachShader(it, fs)
            expect(gl.linkProgram(it).linkStatus.success).toBe(true)
        }
        gl.useProgram(prog)

        val vao = gl.createVertexArray()
        gl.bindVertexArray(vao)

        val vbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
        // Start with zeroed buffer, then patch coordinates via bufferSubData
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, FloatArray(8), GLBufferUsage.DYNAMIC_DRAW)
        gl.bufferSubData(
            GLBufferTarget.ARRAY_BUFFER,
            0,
            floatArrayOf(
                -1f, -1f,
                 1f, -1f,
                 1f,  1f,
                -1f,  1f
            )
        )
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 2, GLDataType.FLOAT, false, 8, 0))

        val ebo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ELEMENT_ARRAY_BUFFER, ebo)
        // CCW triangle (0, 1, 2) and CW triangle (0, 2, 1)
        gl.bufferData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, shortArrayOf(0, 1, 2, 0, 2, 1), GLBufferUsage.STATIC_DRAW)

        // Enable CULL_FACE (BACK, CCW): CW triangle (indices offset=6 bytes) must be culled cleanly!
        gl.enable(GLCapability.CULL_FACE)
        gl.cullFace(GLFaceSide.BACK)
        gl.frontFace(GLWinding.CCW)
        gl.uniform4f((gl.getUniformLocation(prog, "uColor")).also { expect(it).toBeNotNull() }!!, 1f, 0f, 0f, 1f)
        gl.drawElements(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_SHORT, 6)
        val afterCulled = gl.readPixels(32, 32, 1, 1)
        expect(afterCulled[0].toInt() and 0xFF).toEqual(0)

        // Draw CCW triangle (offset = 0) with BLEND 50% green over dark background under SCISSOR_TEST
        gl.enable(GLCapability.BLEND)
        gl.blendFuncSeparate(
            GLBlendFactor.SRC_ALPHA,
            GLBlendFactor.ONE_MINUS_SRC_ALPHA,
            GLBlendFactor.ONE,
            GLBlendFactor.ZERO
        )
        gl.enable(GLCapability.SCISSOR_TEST)
        gl.scissor(0, 0, 40, 64)
        gl.uniform4f((gl.getUniformLocation(prog, "uColor")).also { expect(it).toBeNotNull() }!!, 0f, 1f, 0f, 0.5f)
        gl.drawElements(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_SHORT, 0)

        val insideScissor = gl.readPixels(32, 32, 1, 1)
        expect((insideScissor[1].toInt() and 0xFF) in 120..135).toBe(true)
        val outsideScissor = gl.readPixels(60, 10, 1, 1)
        expect(outsideScissor[1].toInt() and 0xFF).toEqual(0)

        val jpeg = swImpl.captureFrameToJpeg(85)
        expect(jpeg.size > 4 && (jpeg[0].toInt() and 0xFF) == 0xFF && (jpeg[1].toInt() and 0xFF) == 0xD8).toBe(true)

    }

    it("testAlienOffscreenGlContextInstancingFormatsUniformsAndCanvas3DAlienLifecycle") {
        Canvas3DAlienExtension.register()
        Canvas3DRegistry.overrideAllSupportForTesting(hardwareAvailable = true, softwareAvailable = true)

        val session = AlienRenderSession(
            hostFactory = hostFactory,
            initialWidth = 64,
            initialHeight = 64,
            offscreenOnly = true
        )

        val glCanvas = object : Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY,
            width = 64,
            height = 64
        ) {
            override fun resolveActiveFactory(): NativeFactory = session.alienFactory
        }
        glCanvas.ensureNativeImpl()
        val impl = glCanvas.nativeImpl as Canvas3DAlienImpl
        val gl = impl.glContext as AlienOffscreenGlContext

        // Resize surface and verify listener + dimensions
        var resizedTo: Pair<Int, Int>? = null
        impl.setOnSurfaceResized { _, w, h -> resizedTo = w to h }
        impl.resizeSurface(48, 48)
        expect(resizedTo).toEqual(48 to 48)
        expect(impl.getSurfaceWidth()).toEqual(48)
        expect(impl.getSurfaceHeight()).toEqual(48)

        // Texture formats RGB8, R8, RG8, and texParameters/generateMipmap
        val texRgb = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, texRgb)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGB8, 2, 2, byteArrayOf(-1, 0, 0, 0, -1, 0, 0, 0, -1, -1, -1, -1))
        gl.texParameters(
            GLTextureTarget.TEXTURE_2D,
            GLTextureParameters(GLTextureFilter.LINEAR, GLTextureFilter.LINEAR, GLTextureWrap.REPEAT, GLTextureWrap.MIRRORED_REPEAT)
        )
        gl.generateMipmap(GLTextureTarget.TEXTURE_2D)

        val texR8 = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, texR8)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.R8, 2, 2, byteArrayOf(10, 20, 30, 40))

        val texRg8 = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, texRg8)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RG8, 2, 2, byteArrayOf(10, 20, 30, 40, 50, 60, 70, 80))

        // Instanced shader & attributes + UBO binding + uniforms
        val vs = gl.createShader(
            ShaderType.VERTEX,
            """
            #version 300 es
            layout(location = 0) in vec2 aPos;
            layout(location = 1) in vec2 aOffset;
            uniform mat3 uMat3;
            uniform vec2 uScale;
            uniform vec3 uTint;
            uniform float uAlpha;
            out vec4 vColor;
            void main() {
                vec3 p = uMat3 * vec3(aPos * uScale + aOffset, 1.0);
                gl_Position = vec4(p.xy, 0.0, 1.0);
                vColor = vec4(uTint, uAlpha);
            }
            """.trimIndent()
        )
        val fs = gl.createShader(
            ShaderType.FRAGMENT,
            """
            #version 300 es
            precision mediump float;
            in vec4 vColor;
            out vec4 fragColor;
            void main() { fragColor = vColor; }
            """.trimIndent()
        )
        val prog = gl.createProgram(vs, fs)
        expect(prog.linkStatus.success).toBe(true)
        expect(gl.getAttribLocation(prog, "aPos")).toEqual(0)
        expect(gl.getAttribLocation(prog, "aOffset")).toEqual(1)
        expect(gl.getAttribLocation(prog, "missing")).toEqual(-1)

        gl.useProgram(prog)
        gl.uniformMatrix3fv(gl.getUniformLocation(prog, "uMat3")!!, false, floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f))
        gl.uniform2f(gl.getUniformLocation(prog, "uScale")!!, 0.25f, 0.25f)
        gl.uniform3f(gl.getUniformLocation(prog, "uTint")!!, 0.9f, 0.3f, 0.1f)
        gl.uniform1f(gl.getUniformLocation(prog, "uAlpha")!!, 1.0f)

        val vao = gl.createVertexArray()
        gl.bindVertexArray(vao)
        val vbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, floatArrayOf(-1f, -1f, 1f, -1f, 0f, 1f), GLBufferUsage.STATIC_DRAW)
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 2, GLDataType.FLOAT, false, 8, 0))

        val instVbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, instVbo)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, floatArrayOf(-0.4f, 0f, 0.4f, 0f), GLBufferUsage.STATIC_DRAW)
        gl.enableVertexAttribArray(1)
        gl.vertexAttribPointer(GLVertexAttribLayout(1, 2, GLDataType.FLOAT, false, 8, 0))
        gl.vertexAttribDivisor(1, 1)

        gl.clearColor(0f, 0f, 0f, 1f)
        gl.clear(setOf(GLClearBuffer.COLOR))
        gl.drawArraysInstanced(GLPrimitive.TRIANGLES, 0, 3, 2)

        // Also test VBlank callback & present on Canvas3DAlienImpl + Vulkan Canvas3DAlienImpl + dispose
        var beforePresentCount = 0
        impl.setOnBeforeFramePresentListener { _, _ -> beforePresentCount++ }
        var vblankFrames = 0
        impl.setVBlankLoopActive(true) { vblankFrames++ }
        impl.requestSingleRender()
        expect(vblankFrames).toEqual(1)
        expect(beforePresentCount).toEqual(1)
        impl.setVBlankLoopActive(false) {}

        gl.deleteVertexArray(vao)
        gl.deleteBuffer(instVbo)
        gl.deleteBuffer(vbo)
        gl.deleteTexture(texRg8)
        gl.deleteTexture(texR8)
        gl.deleteTexture(texRgb)
        gl.deleteProgram(prog)
        gl.deleteShader(fs)
        gl.deleteShader(vs)
        impl.dispose()

        // Vulkan Canvas3DAlienImpl
        val vkCanvas = object : Canvas3D(
            backend = GpuBackendType.VULKAN,
            acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY,
            width = 32,
            height = 32
        ) {
            override fun resolveActiveFactory(): NativeFactory = session.alienFactory
        }
        vkCanvas.ensureNativeImpl()
        val vkImpl = vkCanvas.nativeImpl as Canvas3DAlienImpl
        expect(vkImpl.vkContext).toBeNotNull()
        vkImpl.resizeSurface(40, 40)
        expect(vkImpl.captureFrameToRgba().size).toEqual(40 * 40 * 4)
        vkImpl.dispose()
    }

    it("exercisesAlienOffscreenGlStateFbosShadersUbosAndAllPrimitiveModes") {
        val gl = AlienOffscreenGlContext(initialWidth = 32, initialHeight = 32)
        expect(gl.surfaceWidth).toEqual(32)
        expect(gl.surfaceHeight).toEqual(32)

        // Capabilities, viewport, scissor, blend states & equations, depth/cull/winding
        gl.viewport(0, 0, 32, 32)
        gl.scissor(0, 0, 32, 32)
        gl.enable(GLCapability.SCISSOR_TEST)
        gl.enable(GLCapability.BLEND)
        gl.enable(GLCapability.DEPTH_TEST)
        gl.enable(GLCapability.CULL_FACE)
        gl.blendColor(0.2f, 0.4f, 0.6f, 0.8f)
        gl.blendFunc(GLBlendFactor.SRC_ALPHA, GLBlendFactor.ONE_MINUS_SRC_ALPHA)
        gl.blendFuncSeparate(
            GLBlendFactor.CONSTANT_COLOR,
            GLBlendFactor.ONE_MINUS_CONSTANT_ALPHA,
            GLBlendFactor.ONE,
            GLBlendFactor.DST_ALPHA
        )
        for (eq in GLBlendEquation.entries) {
            gl.blendEquation(eq)
        }
        for (df in GLCompareFunction.entries) {
            gl.depthFunc(df)
        }
        gl.depthFunc(GLCompareFunction.LEQUAL)
        gl.depthMask(true)
        gl.cullFace(GLFaceSide.FRONT)
        gl.cullFace(GLFaceSide.FRONT_AND_BACK)
        gl.cullFace(GLFaceSide.BACK)
        gl.frontFace(GLWinding.CW)
        gl.frontFace(GLWinding.CCW)
        gl.disable(GLCapability.CULL_FACE)
        gl.disable(GLCapability.BLEND)

        gl.clearColor(0.1f, 0.2f, 0.3f, 1.0f)
        gl.clearDepth(1.0f)
        gl.clearStencil(0)
        gl.clear(setOf(GLClearBuffer.COLOR, GLClearBuffer.DEPTH, GLClearBuffer.STENCIL))

        // Separate shader creation/compilation + error handling
        val badVs = gl.createShader(ShaderType.VERTEX)
        gl.shaderSource(badVs, "not valid glsl !!!")
        gl.compileShader(badVs)
        val unlinkedProg = gl.createProgram()
        gl.attachShader(unlinkedProg, badVs)
        expect(gl.linkProgram(unlinkedProg).linkStatus.success).toBe(false)
        gl.deleteProgram(unlinkedProg)
        gl.deleteShader(badVs)

        var computeErr: Throwable? = null
        val compShader = gl.createShader(ShaderType.COMPUTE, "void main() {}")
        val tmpProg = gl.createProgram()
        try {
            gl.attachShader(tmpProg, compShader)
        } catch (t: IllegalArgumentException) {
            computeErr = t
        }
        expect(computeErr).toBeNotNull()
        gl.deleteProgram(tmpProg)
        gl.deleteShader(compShader)

        // Rich GLSL 300 es program with control flow, loops, builtins, UBOs, mat4, vec4, sampler2D
        val vs = gl.createShader(
            ShaderType.VERTEX,
            """
            #version 300 es
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec2 aUv;
            uniform mat4 uProj;
            uniform vec4 uColorMul;
            out vec2 vUv;
            out vec4 vTint;
            void main() {
                gl_Position = uProj * vec4(aPos, 1.0);
                vUv = aUv;
                vTint = uColorMul;
            }
            """.trimIndent()
        )
        val fs = gl.createShader(
            ShaderType.FRAGMENT,
            """
            #version 300 es
            precision highp float;
            uniform sampler2D uTex;
            uniform int uMode;
            in vec2 vUv;
            in vec4 vTint;
            out vec4 outColor;
            void main() {
                vec4 texel = texture(uTex, vUv);
                float acc = 0.0;
                for (int i = 0; i < 3; i = i + 1) {
                    acc = acc + 0.1;
                }
                float w = (uMode == 1 && acc > 0.1) ? clamp(acc, 0.0, 1.0) : 0.5;
                vec3 lit = mix(texel.rgb, vTint.rgb, w);
                outColor = vec4(lit, 1.0);
            }
            """.trimIndent()
        )
        val prog = gl.createProgram(vs, fs)
        expect(prog.linkStatus.success).toBe(true)
        gl.useProgram(prog)
        gl.uniformBlockBinding(prog, gl.getUniformBlockIndex(prog, "MissingBlock"), 0)

        gl.uniform1i(gl.getUniformLocation(prog, "uMode")!!, 1)
        gl.uniform1i(gl.getUniformLocation(prog, "uTex")!!, 1)
        gl.uniform4f(gl.getUniformLocation(prog, "uColorMul")!!, 0.8f, 0.4f, 0.2f, 1.0f)
        gl.uniformMatrix4fv(
            gl.getUniformLocation(prog, "uProj")!!,
            transpose = true,
            values = floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f
            )
        )

        // Textures + texParameteri + depth texture formats
        gl.activeTexture(AlienOffscreenGlContext.GL_TEXTURE0 + 1)
        val tex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        gl.texImage2D(
            GLTextureTarget.TEXTURE_2D,
            0,
            GLTextureFormat.RGBA8,
            2,
            2,
            byteArrayOf(-1, 0, 0, -1, 0, -1, 0, -1, 0, 0, -1, -1, -1, -1, 0, -1)
        )
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 1, GLTextureFormat.RGBA8, 1, 1, null)
        gl.texParameteri(GLTextureTarget.TEXTURE_2D, AlienOffscreenGlContext.GL_TEXTURE_MIN_FILTER, AlienOffscreenGlContext.GL_LINEAR_MIPMAP_LINEAR)
        gl.texParameteri(GLTextureTarget.TEXTURE_2D, AlienOffscreenGlContext.GL_TEXTURE_MAG_FILTER, AlienOffscreenGlContext.GL_NEAREST)
        gl.texParameteri(GLTextureTarget.TEXTURE_2D, AlienOffscreenGlContext.GL_TEXTURE_WRAP_S, AlienOffscreenGlContext.GL_CLAMP_TO_EDGE)
        gl.texParameteri(GLTextureTarget.TEXTURE_2D, AlienOffscreenGlContext.GL_TEXTURE_WRAP_T, AlienOffscreenGlContext.GL_MIRRORED_REPEAT)

        var badParamErr: Throwable? = null
        try {
            gl.texParameteri(GLTextureTarget.TEXTURE_2D, 0x9999, AlienOffscreenGlContext.GL_LINEAR)
        } catch (t: IllegalArgumentException) {
            badParamErr = t
        }
        expect(badParamErr).toBeNotNull()

        val depthTex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, depthTex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.DEPTH_COMPONENT24, 32, 32, null)
        val dsTex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, dsTex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.DEPTH24_STENCIL8, 32, 32, null)
        val fboColorTex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, fboColorTex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 32, 32, null)

        // Framebuffers + all attachment slots + status + readPixels
        val fbo = gl.createFramebuffer()
        gl.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, fbo)
        expect(gl.checkFramebufferStatus(GLFramebufferTarget.FRAMEBUFFER)).toEqual(GLFramebufferStatus.INCOMPLETE_MISSING_ATTACHMENT)
        gl.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT0, GLTextureTarget.TEXTURE_2D, fboColorTex, 0)
        gl.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT1, GLTextureTarget.TEXTURE_2D, fboColorTex, 0)
        gl.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.DEPTH_ATTACHMENT, GLTextureTarget.TEXTURE_2D, depthTex, 0)
        gl.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.DEPTH_STENCIL_ATTACHMENT, GLTextureTarget.TEXTURE_2D, dsTex, 0)
        expect(gl.checkFramebufferStatus(GLFramebufferTarget.FRAMEBUFFER)).toEqual(GLFramebufferStatus.COMPLETE)

        // Buffers + bufferSubData + VAO + all index/primitive draw paths
        val vao = gl.createVertexArray()
        gl.bindVertexArray(vao)
        val vbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, FloatArray(12), GLBufferUsage.DYNAMIC_DRAW)
        gl.bufferSubData(GLBufferTarget.ARRAY_BUFFER, 0, floatArrayOf(-1f, -1f, 0f, 1f, -1f, 0f, 0f, 1f, 0f, 1f, 1f, 0f))
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 3, GLDataType.FLOAT, false, 12, 0))

        val uvVbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, uvVbo)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, ByteArray(8), GLBufferUsage.STATIC_DRAW)
        gl.bufferSubData(GLBufferTarget.ARRAY_BUFFER, 0, byteArrayOf(0, 0, -1, 0, 0, -1, -1, -1))
        gl.enableVertexAttribArray(1)
        gl.vertexAttribPointer(GLVertexAttribLayout(1, 2, GLDataType.UNSIGNED_BYTE, true, 2, 0))

        val ubo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.UNIFORM_BUFFER, ubo)
        gl.bindBufferBase(GLBufferTarget.UNIFORM_BUFFER, 0, ubo)
        gl.bufferData(GLBufferTarget.UNIFORM_BUFFER, IntArray(4), GLBufferUsage.STREAM_DRAW)
        gl.bufferSubData(GLBufferTarget.UNIFORM_BUFFER, 0, intArrayOf(1, 2, 3, 4))

        val eboByte = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ELEMENT_ARRAY_BUFFER, eboByte)
        gl.bufferData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, byteArrayOf(0, 1, 2), GLBufferUsage.STATIC_DRAW)
        gl.drawElements(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_BYTE, 0)

        val eboShort = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ELEMENT_ARRAY_BUFFER, eboShort)
        gl.bufferData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, ShortArray(3), GLBufferUsage.STATIC_DRAW)
        gl.bufferSubData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, 0, shortArrayOf(0, 1, 2))
        gl.drawElementsInstanced(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_SHORT, 0, 1)

        val eboInt = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ELEMENT_ARRAY_BUFFER, eboInt)
        gl.bufferData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, intArrayOf(0, 1, 2), GLBufferUsage.STATIC_DRAW)
        gl.drawElements(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_INT, 0)

        for (mode in listOf(
            GLPrimitive.POINTS,
            GLPrimitive.LINES,
            GLPrimitive.LINE_STRIP,
            GLPrimitive.LINE_LOOP,
            GLPrimitive.TRIANGLE_STRIP,
            GLPrimitive.TRIANGLE_FAN
        )) {
            gl.drawArrays(mode, 0, 3)
        }

        gl.flush()
        gl.finish()
        expect(gl.readPixels(0, 0, 32, 32, GLReadFormat.RGBA8).size).toEqual(32 * 32 * 4)
        expect(gl.readPixels(0, 0, 32, 32, GLReadFormat.RGB8).size).toEqual(32 * 32 * 3)

        gl.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, null)
        gl.clear(setOf(GLClearBuffer.COLOR, GLClearBuffer.DEPTH))
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 3)
        expect(gl.readDefaultFramebufferRgba().size).toEqual(32 * 32 * 4)
        gl.resizeSurface(24, 24)
        expect(gl.surfaceWidth).toEqual(24)

        gl.disableVertexAttribArray(1)
        gl.deleteVertexArray(vao)
        gl.deleteBuffer(eboInt)
        gl.deleteBuffer(eboShort)
        gl.deleteBuffer(eboByte)
        gl.deleteBuffer(ubo)
        gl.deleteBuffer(uvVbo)
        gl.deleteBuffer(vbo)
        gl.deleteFramebuffer(fbo)
        gl.deleteTexture(fboColorTex)
        gl.deleteTexture(dsTex)
        gl.deleteTexture(depthTex)
        gl.deleteTexture(tex)
        gl.deleteProgram(prog)
        gl.deleteShader(fs)
        gl.deleteShader(vs)
    }

    it("testCanvas3DAlienImplHardwareFallbackAspectRatioBorderRadiusAndExtensionFallback", timeoutMs = 15_000L) {
        Canvas3DRegistry.overrideAllSupportForTesting(hardwareAvailable = true, softwareAvailable = true)
        Canvas3DAlienExtension.register()

        val session = AlienRenderSession(
            hostFactory = hostFactory,
            initialWidth = 200,
            initialHeight = 200,
            offscreenOnly = true
        )

        // Unrelated component hits `else -> null` in Canvas3DAlienExtension.extensionProvider
        expect(AlienExtension.createExtensionNativeImpl(com.nexustools.genericui.component.action.Button("Ignore"), session, hostFactory)).toBeNull()

        // Hardware GL candidate returning DesktopGLContextImpl falls back to null delegate
        val hwGlCanvas = Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_ONLY,
            config = Canvas3DConfig(gl = GLContextAttributes(version = GLContextVersion.ES_3_1)),
            width = 40,
            height = 30
        )
        val alienGl = Canvas3DAlienImpl(hwGlCanvas, activeAcceleration = GpuAcceleration.HARDWARE, session = session)
        expect(alienGl.getDevicePixelRatio()).toEqual(1.0f)
        expect(alienGl.glContext).toBeNotNull()
        alienGl.requestSingleRender() // without vblankCallback
        alienGl.setVBlankLoopActive(true) { _ -> }
        alienGl.setVBlankLoopActive(false) { _ -> }
        alienGl.dispose()

        // CSS aspectRatio + maxWidth/maxHeight + borderRadius via AlienRenderSession
        val styledCanvas = Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY,
            config = Canvas3DConfig(gl = GLContextAttributes(version = GLContextVersion.ES_3_2)),
            width = 48,
            height = 48
        ).apply {
            style.width = CssLength.px(80)
            style.height = null
            style.aspectRatio = CssAspectRatio.of(2f)
            style.maxWidth = CssLength.px(60)
            style.maxHeight = CssLength.px(25)
            style.borderRadius = CssCornerRadii.px(6)
        }
        val styledImpl = Canvas3DAlienImpl(styledCanvas, activeAcceleration = GpuAcceleration.SOFTWARE, session = session)
        styledImpl.applyComponentStyle(styledCanvas.style)
        session.rootNode.addChild(styledImpl.node)
        val frame = session.renderFrameToBuffer(0f)
        expect(frame.width).toEqual(200)
        styledImpl.dispose()

        // Vulkan Canvas3DAlienImpl via provider
        val vkCanvas = Canvas3D(
            backend = GpuBackendType.VULKAN,
            acceleration = GpuAccelerationPolicy.HARDWARE_ONLY,
            width = 24,
            height = 24
        )
        val vkImpl = Canvas3DAlienImpl(vkCanvas, activeAcceleration = GpuAcceleration.HARDWARE, session = session)
        val vkPresent = vkImpl.present(32.0)
        expect(vkPresent.width).toEqual(24)
        expect(vkImpl.vkContext).toBeNotNull()
        vkImpl.dispose()
    }
}
