package com.nexustools.genericui.ext.canvas3d.remote

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.core.AbstractComponent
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
import com.nexustools.genericui.component.media.GLContextInfo
import com.nexustools.genericui.component.media.GLDataType
import com.nexustools.genericui.component.media.GLFaceSide
import com.nexustools.genericui.component.media.GLFramebuffer
import com.nexustools.genericui.component.media.GLFramebufferAttachment
import com.nexustools.genericui.component.media.GLFramebufferTarget
import com.nexustools.genericui.component.media.GLIndexType
import com.nexustools.genericui.component.media.GLPrimitive
import com.nexustools.genericui.component.media.GLProgram
import com.nexustools.genericui.component.media.GLReadFormat
import com.nexustools.genericui.component.media.GLShader
import com.nexustools.genericui.component.media.GLTexture
import com.nexustools.genericui.component.media.GLTextureFilter
import com.nexustools.genericui.component.media.GLTextureFormat
import com.nexustools.genericui.component.media.GLTextureParameters
import com.nexustools.genericui.component.media.GLTextureTarget
import com.nexustools.genericui.component.media.GLTextureWrap
import com.nexustools.genericui.component.media.GLUniformLocation
import com.nexustools.genericui.component.media.GLVertexAttribLayout
import com.nexustools.genericui.component.media.GLWinding
import com.nexustools.genericui.desktop.canvas.DesktopGLContextImpl
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.spi.RemoteClientSessionBridge
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class CapturingBridge3D : RemoteServerSessionBridge {
    override val sessionId: String = "c3d-test"
    override val clientCapabilities: RemoteClientCapabilitiesSnapshot =
        RemoteClientCapabilitiesSnapshot(displayDensityScale = 2.0f)
    val commands = mutableListOf<ByteArray>()
    val sentMessages = mutableListOf<RemoteMessage>()
    override fun allocateComponentId(prefix: String): String = "${prefix}_1"
    override fun send(message: RemoteMessage) { sentMessages.add(message) }
    override fun registerEventListener(componentId: String, listener: (RemoteEventMessage) -> Unit) {}
    override fun unregisterEventListener(componentId: String) {}
    override fun emitCreateComponent(
        componentId: String,
        kind: RemoteComponentKind,
        classPrefix: String,
        htmlTag: String,
        extensionKey: String?,
        initProps: List<RemotePropEntry>
    ) {}
    override fun emitExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {
        commands.add(payload)
    }
}

private class RecordingClientGLContext(
    private val attribMapByProgId: Map<Int, Map<String, Int>> = emptyMap()
) : GLContext {
    override val contextInfo: GLContextInfo = GLContextInfo(
        backend = GLBackendKind.WEBGL2,
        acceleration = GpuAcceleration.HARDWARE,
        renderer = "Recording Client GL"
    )

    private var seq = 100
    val log = mutableListOf<String>()
    val createdFbos = mutableListOf<GLFramebuffer>()
    val boundFbos = mutableListOf<Pair<GLFramebufferTarget, Int?>>()
    val attachedFbos = mutableListOf<String>()
    val deletedFbos = mutableListOf<Int>()
    val enabledAttribs = mutableListOf<Int>()
    val disabledAttribs = mutableListOf<Int>()
    val attribPointers = mutableListOf<GLVertexAttribLayout>()

    override fun viewport(x: Int, y: Int, width: Int, height: Int) { log.add("viewport:$x,$y,$width,$height") }
    override fun scissor(x: Int, y: Int, width: Int, height: Int) { log.add("scissor:$x,$y,$width,$height") }
    override fun clearColor(r: Float, g: Float, b: Float, a: Float) { log.add("clearColor:$r,$g,$b,$a") }
    override fun clearDepth(depth: Float) { log.add("clearDepth:$depth") }
    override fun clearStencil(stencil: Int) { log.add("clearStencil:$stencil") }
    override fun clear(buffers: Set<GLClearBuffer>) { log.add("clear:${buffers.map { it.name }.sorted()}") }
    override fun enable(capability: GLCapability) { log.add("enable:${capability.name}") }
    override fun disable(capability: GLCapability) { log.add("disable:${capability.name}") }
    override fun blendFunc(sfactor: GLBlendFactor, dfactor: GLBlendFactor) { log.add("blendFunc:${sfactor.name},${dfactor.name}") }
    override fun blendFuncSeparate(srcRGB: GLBlendFactor, dstRGB: GLBlendFactor, srcAlpha: GLBlendFactor, dstAlpha: GLBlendFactor) {
        log.add("blendFuncSep:${srcRGB.name},${dstRGB.name},${srcAlpha.name},${dstAlpha.name}")
    }
    override fun blendEquation(mode: GLBlendEquation) { log.add("blendEq:${mode.name}") }
    override fun depthFunc(func: GLCompareFunction) { log.add("depthFunc:${func.name}") }
    override fun depthMask(flag: Boolean) { log.add("depthMask:$flag") }
    override fun cullFace(mode: GLFaceSide) { log.add("cullFace:${mode.name}") }
    override fun frontFace(mode: GLWinding) { log.add("frontFace:${mode.name}") }
    override fun createShader(type: ShaderType, source: String): GLShader = GLShader(seq++, type, GLCompileStatus(true))
    override fun deleteShader(shader: GLShader) { log.add("deleteShader:${shader.id}") }
    override fun createProgram(vertexShader: GLShader, fragmentShader: GLShader): GLProgram = GLProgram(seq++)
    override fun useProgram(program: GLProgram?) { log.add("useProgram:${program?.id}") }
    override fun deleteProgram(program: GLProgram) { log.add("deleteProgram:${program.id}") }
    override fun getAttribLocation(program: GLProgram, name: String): Int =
        attribMapByProgId[program.id]?.get(name) ?: 0
    override fun getUniformLocation(program: GLProgram, name: String): GLUniformLocation = GLUniformLocation(seq++, name)
    override fun uniform1i(location: GLUniformLocation, v0: Int) { log.add("u1i:${location.name}=$v0") }
    override fun uniform1f(location: GLUniformLocation, v0: Float) { log.add("u1f:${location.name}=$v0") }
    override fun uniform2f(location: GLUniformLocation, v0: Float, v1: Float) { log.add("u2f:${location.name}=$v0,$v1") }
    override fun uniform3f(location: GLUniformLocation, v0: Float, v1: Float, v2: Float) { log.add("u3f:${location.name}=$v0,$v1,$v2") }
    override fun uniform4f(location: GLUniformLocation, v0: Float, v1: Float, v2: Float, v3: Float) { log.add("u4f:${location.name}=$v0,$v1,$v2,$v3") }
    override fun uniformMatrix3fv(location: GLUniformLocation, transpose: Boolean, values: FloatArray) { log.add("umat3:${location.name}:${values.size}") }
    override fun uniformMatrix4fv(location: GLUniformLocation, transpose: Boolean, values: FloatArray) { log.add("umat4:${location.name}:${values.size}") }
    override fun createBuffer(): GLBuffer = GLBuffer(seq++)
    override fun bindBuffer(target: GLBufferTarget, buffer: GLBuffer?) { log.add("bindBuf:${target.name}:${buffer?.id}") }
    override fun bufferData(target: GLBufferTarget, data: FloatArray, usage: GLBufferUsage) { log.add("bufFloat:${data.size}") }
    override fun bufferData(target: GLBufferTarget, data: IntArray, usage: GLBufferUsage) { log.add("bufInt:${data.size}") }
    override fun bufferData(target: GLBufferTarget, data: ShortArray, usage: GLBufferUsage) { log.add("bufShort:${data.size}") }
    override fun bufferData(target: GLBufferTarget, data: ByteArray, usage: GLBufferUsage) { log.add("bufByte:${data.size}") }
    override fun deleteBuffer(buffer: GLBuffer) { log.add("deleteBuf:${buffer.id}") }
    override fun enableVertexAttribArray(index: Int) { enabledAttribs.add(index) }
    override fun disableVertexAttribArray(index: Int) { disabledAttribs.add(index) }
    override fun vertexAttribPointer(layout: GLVertexAttribLayout) { attribPointers.add(layout) }
    override fun createTexture(): GLTexture = GLTexture(seq++)
    override fun bindTexture(target: GLTextureTarget, texture: GLTexture?) { log.add("bindTex:${target.name}:${texture?.id}") }
    override fun activeTexture(unit: Int) { log.add("activeTex:$unit") }
    override fun texImage2D(target: GLTextureTarget, level: Int, format: GLTextureFormat, width: Int, height: Int, bytes: ByteArray?) {
        log.add("texImage2D:${width}x${height}:${bytes?.size}")
    }
    override fun texParameters(target: GLTextureTarget, params: GLTextureParameters) { log.add("texParams:${params.minFilter.name}") }
    override fun generateMipmap(target: GLTextureTarget) { log.add("genMip:${target.name}") }
    override fun deleteTexture(texture: GLTexture) { log.add("deleteTex:${texture.id}") }
    override fun createFramebuffer(): GLFramebuffer = GLFramebuffer(seq++).also { createdFbos.add(it) }
    override fun bindFramebuffer(target: GLFramebufferTarget, framebuffer: GLFramebuffer?) { boundFbos.add(target to framebuffer?.id) }
    override fun framebufferTexture2D(
        target: GLFramebufferTarget,
        attachment: GLFramebufferAttachment,
        textarget: GLTextureTarget,
        texture: GLTexture,
        level: Int
    ) {
        attachedFbos.add("${target.name}:${attachment.name}:${textarget.name}:${texture.id}:$level")
    }
    override fun deleteFramebuffer(framebuffer: GLFramebuffer) { deletedFbos.add(framebuffer.id) }
    override fun drawArrays(mode: GLPrimitive, first: Int, count: Int) { log.add("drawArrays:${mode.name}:$first:$count") }
    override fun drawElements(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int) { log.add("drawElements:${mode.name}:$count") }
    override fun drawArraysInstanced(mode: GLPrimitive, first: Int, count: Int, instanceCount: Int) { log.add("drawArraysInst:$instanceCount") }
    override fun drawElementsInstanced(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int, instanceCount: Int) { log.add("drawElementsInst:$instanceCount") }
    override fun readPixels(x: Int, y: Int, width: Int, height: Int, format: GLReadFormat): ByteArray = ByteArray(width * height * 4)
    override fun finish() { log.add("finish") }
    override fun flush() { log.add("flush") }
}

private class DummyClientSessionBridge : RemoteClientSessionBridge {
    override fun findComponent(componentId: String): AbstractComponent? = null
    override fun sendEvent(event: RemoteEventMessage) {}
    override fun sendExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray) {}
}

@JestSuite
val canvas3dRemoteExtensionSuite: JestSuiteNode = jestSuite("Canvas3DRemoteExtensionTest") {

    afterEach {
        Canvas3DRegistry.resetForTesting()
    }

    it("installs Canvas3DRemoteExtension and replays full GL command batch including attribs and FBOs") {
        Canvas3DRemoteExtension.install()
        expect(Canvas3DRemoteExtension.isInstalled()).toBe(true)

        val bridge = CapturingBridge3D()
        val gl = RemoteGLContext("c3d_1", bridge)
        expect(gl.contextInfo.backend).toEqual(GLBackendKind.WEBGL2)
        expect(gl.contextInfo.acceleration).toEqual(GpuAcceleration.HARDWARE)

        // flushBatch when empty is a no-op
        gl.flushBatch()
        expect(bridge.commands.size).toEqual(0)

        val vs = gl.createShader(ShaderType.VERTEX, "void main() { gl_Position = vec4(0.0); }")
        val fs = gl.createShader(ShaderType.FRAGMENT, "void main() { gl_FragColor = vec4(1.0); }")
        val prog1 = gl.createProgram(vs, fs)
        val prog2 = gl.createProgram(vs, fs)

        // Sequential deterministic attribute allocation per (program.id, name)
        val p1Pos = gl.getAttribLocation(prog1, "aPos")
        val p1Color = gl.getAttribLocation(prog1, "aColor")
        val p1PosAgain = gl.getAttribLocation(prog1, "aPos")
        val p2Normal = gl.getAttribLocation(prog2, "aNormal")
        val p2Uv = gl.getAttribLocation(prog2, "aUv")
        expect(p1Pos).toEqual(0)
        expect(p1Color).toEqual(1)
        expect(p1PosAgain).toEqual(0)
        expect(p2Normal).toEqual(0)
        expect(p2Uv).toEqual(1)

        gl.viewport(0, 0, 128, 128)
        gl.scissor(4, 4, 120, 120)
        gl.clearColor(0.1f, 0.2f, 0.3f, 1.0f)
        gl.clearDepth(0.9f)
        gl.clearStencil(1)
        gl.clear(setOf(GLClearBuffer.COLOR, GLClearBuffer.DEPTH, GLClearBuffer.STENCIL))
        gl.enable(GLCapability.DEPTH_TEST)
        gl.disable(GLCapability.SCISSOR_TEST)
        gl.blendFunc(GLBlendFactor.SRC_ALPHA, GLBlendFactor.ONE_MINUS_SRC_ALPHA)
        gl.blendFuncSeparate(GLBlendFactor.SRC_ALPHA, GLBlendFactor.ONE_MINUS_SRC_ALPHA, GLBlendFactor.ONE, GLBlendFactor.ZERO)
        gl.blendEquation(GLBlendEquation.FUNC_ADD)
        gl.depthFunc(GLCompareFunction.LEQUAL)
        gl.depthMask(true)
        gl.cullFace(GLFaceSide.BACK)
        gl.frontFace(GLWinding.CCW)

        gl.useProgram(prog1)
        val uInt = gl.getUniformLocation(prog1, "uTex")
        val uF1 = gl.getUniformLocation(prog1, "uF1")
        val uF2 = gl.getUniformLocation(prog1, "uF2")
        val uF3 = gl.getUniformLocation(prog1, "uF3")
        val uF4 = gl.getUniformLocation(prog1, "uF4")
        val uM3 = gl.getUniformLocation(prog1, "uM3")
        val uM4 = gl.getUniformLocation(prog1, "uM4")
        gl.uniform1i(uInt, 0)
        gl.uniform1f(uF1, 1.5f)
        gl.uniform2f(uF2, 1f, 2f)
        gl.uniform3f(uF3, 1f, 2f, 3f)
        gl.uniform4f(uF4, 1f, 2f, 3f, 4f)
        gl.uniformMatrix3fv(uM3, false, FloatArray(9) { 1f })
        gl.uniformMatrix4fv(uM4, true, FloatArray(16) { 1f })

        val vbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f), GLBufferUsage.STATIC_DRAW)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, intArrayOf(1, 2, 3), GLBufferUsage.DYNAMIC_DRAW)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, shortArrayOf(0, 1, 2), GLBufferUsage.STATIC_DRAW)
        gl.bufferData(GLBufferTarget.ARRAY_BUFFER, byteArrayOf(1, 2, 3, 4), GLBufferUsage.STREAM_DRAW)

        gl.enableVertexAttribArray(p1Pos)
        gl.enableVertexAttribArray(p1Color)
        gl.vertexAttribPointer(GLVertexAttribLayout(p1Color, 4, GLDataType.FLOAT, false, 16, 0))
        gl.disableVertexAttribArray(p1Color)

        gl.useProgram(prog2)
        gl.enableVertexAttribArray(p2Uv)
        gl.vertexAttribPointer(GLVertexAttribLayout(p2Uv, 2, GLDataType.FLOAT, true, 8, 0))

        val tex = gl.createTexture()
        gl.activeTexture(0)
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 32, 32, byteArrayOf(1, 2, 3, 4))
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 32, 32, null)
        gl.texParameters(
            GLTextureTarget.TEXTURE_2D,
            GLTextureParameters(GLTextureFilter.LINEAR, GLTextureFilter.NEAREST, GLTextureWrap.REPEAT, GLTextureWrap.CLAMP_TO_EDGE)
        )
        gl.generateMipmap(GLTextureTarget.TEXTURE_2D)

        val fbo = gl.createFramebuffer()
        gl.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, fbo)
        gl.framebufferTexture2D(
            GLFramebufferTarget.FRAMEBUFFER,
            GLFramebufferAttachment.COLOR_ATTACHMENT0,
            GLTextureTarget.TEXTURE_2D,
            tex,
            0
        )
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 3)
        gl.drawElements(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_SHORT, 0)
        gl.drawArraysInstanced(GLPrimitive.TRIANGLES, 0, 3, 2)
        gl.drawElementsInstanced(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_SHORT, 0, 4)
        gl.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, null)
        gl.deleteFramebuffer(fbo)
        gl.deleteTexture(tex)
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, null)
        gl.deleteBuffer(vbo)
        gl.useProgram(null)
        gl.deleteProgram(prog2)
        gl.deleteProgram(prog1)
        gl.deleteShader(fs)
        gl.deleteShader(vs)
        gl.flush()
        gl.finish()

        expect(bridge.commands.size).toEqual(2)

        // Replay against RecordingClientGLContext with custom client attribute mappings:
        // client prog1 is id 102, prog2 is id 103
        val clientGl = RecordingClientGLContext(
            attribMapByProgId = mapOf(
                102 to mapOf("aPos" to 5, "aColor" to 7),
                103 to mapOf("aNormal" to 2, "aUv" to 9)
            )
        )
        val table = Canvas3DRemoteCommandEncoder.ClientGlHandleTable()
        var flushCallbacks = 0
        val count1 = Canvas3DRemoteCommandEncoder.replayBatch(bridge.commands[0], clientGl, table) { flushCallbacks++ }
        val count2 = Canvas3DRemoteCommandEncoder.replayBatch(bridge.commands[1], clientGl, table) { flushCallbacks++ }
        expect(count1 > 40).toBe(true)
        expect(count2).toEqual(1)
        expect(flushCallbacks).toEqual(2)

        // Verify attribute remapping across prog1 and prog2
        expect(clientGl.enabledAttribs).toEqual(listOf(5, 7, 9))
        expect(clientGl.disabledAttribs).toEqual(listOf(7))
        expect(clientGl.attribPointers.size).toEqual(2)
        expect(clientGl.attribPointers[0].index).toEqual(7)
        expect(clientGl.attribPointers[1].index).toEqual(9)

        // Verify framebuffer lifecycle round-trip
        expect(clientGl.createdFbos.size).toEqual(1)
        val clientFboId = clientGl.createdFbos[0].id
        expect(clientGl.boundFbos).toEqual(
            listOf(
                GLFramebufferTarget.FRAMEBUFFER to clientFboId,
                GLFramebufferTarget.FRAMEBUFFER to null
            )
        )
        expect(clientGl.attachedFbos.size).toEqual(1)
        expect(clientGl.attachedFbos[0].startsWith("FRAMEBUFFER:COLOR_ATTACHMENT0:TEXTURE_2D:")).toBe(true)
        expect(clientGl.deletedFbos).toEqual(listOf(clientFboId))
        expect(table.framebuffers.isEmpty()).toBe(true)
        expect(table.programs.isEmpty()).toBe(true)
        expect(table.shaders.isEmpty()).toBe(true)
    }

    it("fails fast on unsupported Remote readPixels and captureFrame operations and exercises ProxyHandler") {
        Canvas3DRegistry.overrideSupportForTesting(
            GpuBackendType.OPENGL_ES,
            GpuBackendSupport(GpuBackendType.OPENGL_ES, hardwareAvailable = true, softwareAvailable = true)
        )
        val bridge = CapturingBridge3D()
        val gl = RemoteGLContext("c3d_err", bridge)

        var readPixelsError: Throwable? = null
        try {
            gl.readPixels(0, 0, 16, 16, GLReadFormat.RGBA8)
        } catch (t: Throwable) {
            readPixelsError = t
        }
        expect(readPixelsError is UnsupportedBackendCapabilityException).toBe(true)
        val rpe = readPixelsError as UnsupportedBackendCapabilityException
        expect(rpe.capability).toEqual("canvas3d.readPixels")
        expect(rpe.backendName).toEqual("Remote")

        val canvas = Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
            width = 320,
            height = 240
        )
        val handler = Canvas3DRemoteProxyHandler()
        expect(handler.extensionKey).toEqual(Canvas3DRemoteExtension.EXTENSION_KEY)
        expect(handler.supportsServerComponent(canvas)).toBe(true)

        val nativeImpl = handler.createServerNativeImpl(canvas, bridge) as RemoteCanvas3DNativeImpl
        expect(nativeImpl.getSurfaceWidth()).toEqual(320)
        expect(nativeImpl.getSurfaceHeight()).toEqual(240)
        expect(nativeImpl.getDevicePixelRatio()).toEqual(2.0f)
        expect(nativeImpl.getRenderingContext() === nativeImpl.glContext).toBe(true)

        var createdWidth = 0
        nativeImpl.setOnSurfaceCreated { _, w, _ -> createdWidth = w }
        expect(createdWidth).toEqual(320)
        nativeImpl.setOnSurfaceResized { _, _, _ -> }
        nativeImpl.setOnBeforeFramePresentListener { _, _ -> }
        nativeImpl.setPointerEventsPassThrough(true)
        nativeImpl.setVBlankLoopActive(true) {}
        nativeImpl.setVBlankLoopActive(false) {}

        var rgbaErr: Throwable? = null
        try {
            nativeImpl.captureFrameToRgba()
        } catch (t: Throwable) {
            rgbaErr = t
        }
        expect(rgbaErr is UnsupportedBackendCapabilityException).toBe(true)
        expect((rgbaErr as UnsupportedBackendCapabilityException).capability).toEqual("canvas3d.captureFrame")

        var jpgErr: Throwable? = null
        try {
            nativeImpl.captureFrameToJpeg(80)
        } catch (t: Throwable) {
            jpgErr = t
        }
        expect(jpgErr is UnsupportedBackendCapabilityException).toBe(true)
        expect((jpgErr as UnsupportedBackendCapabilityException).capability).toEqual("canvas3d.captureFrame")

        // Replay server commands onto a DesktopGLContextImpl-backed client Canvas3D via handler
        val serverGl = nativeImpl.glContext as RemoteGLContext
        serverGl.clearColor(0.25f, 0.5f, 0.75f, 1.0f)
        serverGl.clear(setOf(GLClearBuffer.COLOR))
        val fbo = serverGl.createFramebuffer()
        serverGl.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, fbo)
        serverGl.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, null)
        serverGl.deleteFramebuffer(fbo)
        serverGl.flush()

        val clientCanvas = handler.createClientComponent(
            componentId = "c3d_1",
            classPrefix = "canvas3d",
            htmlTag = "canvas",
            initProps = listOf(RemotePropEntry.ofInt("width", 64), RemotePropEntry.ofInt("height", 64)),
            session = DummyClientSessionBridge()
        ) as Canvas3D
        expect(clientCanvas.style.width).toEqual(CssLength.px(64))
        handler.handleClientExtensionCommand("c3d_1", clientCanvas, bridge.commands.last(), DummyClientSessionBridge())
        val clientGl = clientCanvas.glContext as DesktopGLContextImpl
        val rgba = clientGl.readPixels(32, 32, 1, 1, GLReadFormat.RGBA8)
        expect((rgba[2].toInt() and 0xFF) > 170).toBe(true)

        var badOpErr: Throwable? = null
        try {
            Canvas3DRemoteCommandOp.fromCode(127)
        } catch (t: Throwable) {
            badOpErr = t
        }
        expect(badOpErr is IllegalArgumentException).toBe(true)
    }
}
