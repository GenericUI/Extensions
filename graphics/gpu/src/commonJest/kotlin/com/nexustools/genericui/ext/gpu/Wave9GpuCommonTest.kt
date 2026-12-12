package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.AbstractCanvas
import com.nexustools.genericui.component.media.GLBackendKind
import com.nexustools.genericui.component.media.GLBlendEquation
import com.nexustools.genericui.component.media.GLBlendFactor
import com.nexustools.genericui.component.media.GLBuffer
import com.nexustools.genericui.component.media.GLBufferTarget
import com.nexustools.genericui.component.media.GLBufferUsage
import com.nexustools.genericui.component.media.GLCapability
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.component.media.GLCompareFunction
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.GLContextInfo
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
import com.nexustools.genericui.component.media.GLTexture
import com.nexustools.genericui.component.media.GLTextureFilter
import com.nexustools.genericui.component.media.GLTextureFormat
import com.nexustools.genericui.component.media.GLTextureParameters
import com.nexustools.genericui.component.media.GLTextureTarget
import com.nexustools.genericui.component.media.GLTextureWrap
import com.nexustools.genericui.component.media.GLUniformLocation
import com.nexustools.genericui.component.media.GLVertexAttribLayout
import com.nexustools.genericui.component.media.GLWinding
import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKAddressMode
import com.nexustools.genericui.component.media.VKBackendKind
import com.nexustools.genericui.component.media.VKBindGroup
import com.nexustools.genericui.component.media.VKBindGroupDescriptor
import com.nexustools.genericui.component.media.VKBindGroupEntry
import com.nexustools.genericui.component.media.VKBindingLayout
import com.nexustools.genericui.component.media.VKBindingType
import com.nexustools.genericui.component.media.VKBlendState
import com.nexustools.genericui.component.media.VKBuffer
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.component.media.VKContextInfo
import com.nexustools.genericui.component.media.VKDeviceType
import com.nexustools.genericui.component.media.VKFilter
import com.nexustools.genericui.component.media.VKLoadOp
import com.nexustools.genericui.component.media.VKPipeline
import com.nexustools.genericui.component.media.VKPrimitiveTopology
import com.nexustools.genericui.component.media.VKRenderPassDescriptor
import com.nexustools.genericui.component.media.VKRenderPipelineDescriptor
import com.nexustools.genericui.component.media.VKRenderTarget
import com.nexustools.genericui.component.media.VKSampler
import com.nexustools.genericui.component.media.VKSamplerDescriptor
import com.nexustools.genericui.component.media.VKShaderModule
import com.nexustools.genericui.component.media.VKTexture
import com.nexustools.genericui.component.media.VKTextureDescriptor
import com.nexustools.genericui.component.media.VKTextureFormat
import com.nexustools.genericui.component.media.VKTextureUsage
import com.nexustools.genericui.component.media.VKVertexAttribute
import com.nexustools.genericui.component.media.VKVertexLayout
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.canvas.DesktopGLContextImpl
import com.nexustools.genericui.desktop.canvas.DesktopVKContextImpl
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.media.AbstractCanvasNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private open class Wave9MinimalVKContext : VKContext {
    override val contextInfo: VKContextInfo = VKContextInfo(
        backend = VKBackendKind.VULKAN_NATIVE,
        deviceName = "Wave9VK",
        deviceType = VKDeviceType.VIRTUAL_GPU,
        acceleration = GpuAcceleration.SOFTWARE
    )
    override val swapchainWidth: Int = 16
    override val swapchainHeight: Int = 16
    override val currentImageIndex: Int = 0
    var waitIdleCount = 0

    override fun beginRenderPass(descriptor: VKRenderPassDescriptor) {}
    override fun endRenderPass() {}
    override fun setViewport(x: Float, y: Float, width: Float, height: Float, minDepth: Float, maxDepth: Float) {}
    override fun setScissor(x: Int, y: Int, width: Int, height: Int) {}
    override fun createShaderModule(source: GpuShaderStageSource): VKShaderModule = VKShaderModule(1L, source.stage)
    override fun destroyShaderModule(module: VKShaderModule) {}
    override fun createRenderPipeline(descriptor: VKRenderPipelineDescriptor): VKPipeline = VKPipeline(1L)
    override fun bindPipeline(pipeline: VKPipeline) {}
    override fun destroyPipeline(pipeline: VKPipeline) {}
    override fun createBuffer(descriptor: VKBufferDescriptor): VKBuffer = VKBuffer(1L, descriptor.sizeBytes, descriptor.usage)
    override fun writeBuffer(buffer: VKBuffer, data: ByteArray, offsetBytes: Long) {}
    override fun writeBuffer(buffer: VKBuffer, data: FloatArray, offsetBytes: Long) {}
    override fun destroyBuffer(buffer: VKBuffer) {}
    override fun createTexture(descriptor: VKTextureDescriptor, initialRgbaBytes: ByteArray?): VKTexture =
        VKTexture(1L, descriptor.width, descriptor.height, descriptor.format)
    override fun writeTexture(texture: VKTexture, width: Int, height: Int, rgbaBytes: ByteArray) {}
    override fun destroyTexture(texture: VKTexture) {}
    override fun createSampler(descriptor: VKSamplerDescriptor): VKSampler = VKSampler(1L)
    override fun destroySampler(sampler: VKSampler) {}
    override fun createRenderTarget(width: Int, height: Int, format: VKTextureFormat): VKRenderTarget =
        VKRenderTarget(1L, width, height, VKTexture(1L, width, height, format))
    override fun destroyRenderTarget(target: VKRenderTarget) {}
    override fun createBindGroup(descriptor: VKBindGroupDescriptor): VKBindGroup = VKBindGroup(1L)
    override fun setBindGroup(index: Int, bindGroup: VKBindGroup) {}
    override fun destroyBindGroup(bindGroup: VKBindGroup) {}
    override fun bindVertexBuffer(buffer: VKBuffer, binding: Int, offsetBytes: Long) {}
    override fun bindIndexBuffer(buffer: VKBuffer, indexType: GLIndexType, offsetBytes: Long) {}
    override fun pushConstants(pipeline: VKPipeline, values: FloatArray) {}
    override fun draw(vertexCount: Int, instanceCount: Int, firstVertex: Int, firstInstance: Int) {}
    override fun drawIndexed(indexCount: Int, instanceCount: Int, firstIndex: Int, vertexOffset: Int, firstInstance: Int) {}
    override fun readPixels(x: Int, y: Int, width: Int, height: Int): ByteArray = ByteArray(width * height * 4)
    override fun waitIdle() { waitIdleCount++ }
}

private class Wave9ReadbackVKContext(private val raw: ByteArray) : Wave9MinimalVKContext() {
    override fun readBufferBytes(buffer: VKBuffer, offsetBytes: Long, byteLength: Int): ByteArray = raw
}

private class Wave9MinimalGLContext : GLContext {
    override val contextInfo: GLContextInfo = GLContextInfo(
        backend = GLBackendKind.WEBGL2,
        renderer = "Wave9GL",
        vendor = "Test"
    )
    var lastShaderSource: String = ""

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
    override fun createShader(type: ShaderType, source: String): GLShader {
        lastShaderSource = source
        return GLShader(1, type)
    }
    override fun deleteShader(shader: GLShader) {}
    override fun createProgram(vertexShader: GLShader, fragmentShader: GLShader): GLProgram = GLProgram(1)
    override fun useProgram(program: GLProgram?) {}
    override fun deleteProgram(program: GLProgram) {}
    override fun getAttribLocation(program: GLProgram, name: String): Int = 0
    override fun getUniformLocation(program: GLProgram, name: String): GLUniformLocation? = GLUniformLocation(1)
    override fun uniform1i(location: GLUniformLocation, v0: Int) {}
    override fun uniform1f(location: GLUniformLocation, v0: Float) {}
    override fun uniform2f(location: GLUniformLocation, v0: Float, v1: Float) {}
    override fun uniform3f(location: GLUniformLocation, v0: Float, v1: Float, v2: Float) {}
    override fun uniform4f(location: GLUniformLocation, v0: Float, v1: Float, v2: Float, v3: Float) {}
    override fun uniformMatrix3fv(location: GLUniformLocation, transpose: Boolean, values: FloatArray) {}
    override fun uniformMatrix4fv(location: GLUniformLocation, transpose: Boolean, values: FloatArray) {}
    override fun createBuffer(): GLBuffer = GLBuffer(1)
    override fun bindBuffer(target: GLBufferTarget, buffer: GLBuffer?) {}
    override fun bufferData(target: GLBufferTarget, data: FloatArray, usage: GLBufferUsage) {}
    override fun bufferData(target: GLBufferTarget, data: IntArray, usage: GLBufferUsage) {}
    override fun bufferData(target: GLBufferTarget, data: ShortArray, usage: GLBufferUsage) {}
    override fun bufferData(target: GLBufferTarget, data: ByteArray, usage: GLBufferUsage) {}
    override fun deleteBuffer(buffer: GLBuffer) {}
    override fun enableVertexAttribArray(index: Int) {}
    override fun disableVertexAttribArray(index: Int) {}
    override fun vertexAttribPointer(layout: GLVertexAttribLayout) {}
    override fun createTexture(): GLTexture = GLTexture(1)
    override fun bindTexture(target: GLTextureTarget, texture: GLTexture?) {}
    override fun activeTexture(unit: Int) {}
    override fun texImage2D(target: GLTextureTarget, level: Int, format: GLTextureFormat, width: Int, height: Int, bytes: ByteArray?) {}
    override fun texParameters(target: GLTextureTarget, params: GLTextureParameters) {}
    override fun generateMipmap(target: GLTextureTarget) {}
    override fun deleteTexture(texture: GLTexture) {}
    override fun createFramebuffer(): GLFramebuffer = GLFramebuffer(1)
    override fun bindFramebuffer(target: GLFramebufferTarget, framebuffer: GLFramebuffer?) {}
    override fun framebufferTexture2D(target: GLFramebufferTarget, attachment: GLFramebufferAttachment, textarget: GLTextureTarget, texture: GLTexture, level: Int) {}
    override fun deleteFramebuffer(framebuffer: GLFramebuffer) {}
    override fun drawArrays(mode: GLPrimitive, first: Int, count: Int) {}
    override fun drawElements(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int) {}
    override fun drawArraysInstanced(mode: GLPrimitive, first: Int, count: Int, instanceCount: Int) {}
    override fun drawElementsInstanced(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int, instanceCount: Int) {}
    override fun readPixels(x: Int, y: Int, width: Int, height: Int, format: GLReadFormat): ByteArray = ByteArray(width * height * 4)
    override fun finish() {}
    override fun flush() {}
}

private open class Wave9MinimalGpuOffscreenContext(
    override val backendType: GpuBackendType = GpuBackendType.VULKAN,
    override val vkContext: VKContext? = null,
    override val glContext: GLContext? = null
) : GpuOffscreenContext {
    override val deviceName: String = "W9MockGpu"
    override val apiVersion: String = "1.0"
    override fun uploadTexture(imageBuffer: ImageBuffer): GpuTexture = GpuTexture(1L, imageBuffer.width, imageBuffer.height, PixelFormat.RGBA_8888, backendType)
    override fun updateTexture(texture: GpuTexture, imageBuffer: ImageBuffer) {}
    override fun createEmptyTexture(width: Int, height: Int, pixelFormat: PixelFormat): GpuTexture = GpuTexture(2L, width, height, pixelFormat, backendType)
    override fun downloadTexture(texture: GpuTexture): ImageBuffer = ImageBuffer(texture.width, texture.height, texture.pixelFormat)
    override fun destroyTexture(texture: GpuTexture) {}
    override fun createBuffer(sizeBytes: Long, usage: GpuBufferUsage): GpuBuffer = GpuBuffer(1L, sizeBytes, usage, backendType)
    override fun uploadBufferFloats(buffer: GpuBuffer, data: FloatArray) {}
    override fun destroyBuffer(buffer: GpuBuffer) {}
    override fun compileComputeOrFragmentKernel(vulkanGlsl450: String, gles300Shader: String): GpuShaderProgram =
        GpuShaderProgram(1L, vulkanGlsl450, gles300Shader, GpuShaderStage.COMPUTE, backendType)
    override fun destroyShaderProgram(program: GpuShaderProgram) {}
    override fun dispatchImageKernel(program: GpuShaderProgram, inputs: List<GpuTexture>, output: GpuTexture, uniforms: FloatArray) {}
}

private class Wave9ReadbackGpuOffscreenContext(private val raw: ByteArray) : Wave9MinimalGpuOffscreenContext() {
    override fun downloadBufferBytes(buffer: GpuBuffer, offset: Long, byteLength: Int): ByteArray = raw
}

private object Wave9DummyNativeFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w9-canvas-factory"
    override fun createApplication(): ApplicationNativeImpl<*> = throw UnsupportedOperationException()
    override fun createWindow(): WindowNativeImpl<*> = throw UnsupportedOperationException()
    override fun createMenuBar() = throw UnsupportedOperationException()
    override fun createMenu() = throw UnsupportedOperationException()
    override fun createMenuItem(checkable: Boolean, radio: Boolean) = throw UnsupportedOperationException()
    override fun createContextMenu() = throw UnsupportedOperationException()
    override fun createDockWorkspace() = throw UnsupportedOperationException()
    override fun createDockArea() = throw UnsupportedOperationException()
    override fun createDockGroup() = throw UnsupportedOperationException()
    override fun createDockPanel() = throw UnsupportedOperationException()
    override fun createDockWindow() = throw UnsupportedOperationException()
    override fun createToolPalette() = throw UnsupportedOperationException()
    override fun createContainer(classPrefix: String) = throw UnsupportedOperationException()
    override fun createStyledContainer(classPrefix: String, tagName: String) = throw UnsupportedOperationException()
    override fun createBookContainer() = throw UnsupportedOperationException()
    override fun createScrollView() = throw UnsupportedOperationException()
    override fun createDivider() = throw UnsupportedOperationException()
    override fun createText(tagName: String, classPrefix: String) = throw UnsupportedOperationException()
    override fun createMarkdownView() = throw UnsupportedOperationException()
    override fun createImage() = throw UnsupportedOperationException()
    override fun createTable() = throw UnsupportedOperationException()
    override fun createButton(classPrefix: String) = throw UnsupportedOperationException()
    override fun createStyledButton(classPrefix: String) = throw UnsupportedOperationException()
    override fun createDropdown() = throw UnsupportedOperationException()
    override fun createTextInput(multiline: Boolean) = throw UnsupportedOperationException()
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String) = throw UnsupportedOperationException()
    override fun createSelect() = throw UnsupportedOperationException()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean) = throw UnsupportedOperationException()
    override fun createRangeSlider() = throw UnsupportedOperationException()
    override fun createTab(closable: Boolean) = throw UnsupportedOperationException()
    override fun createTabContainer() = throw UnsupportedOperationException()
    override fun createNavbar() = throw UnsupportedOperationException()
    override fun createBottomNavigationBar() = throw UnsupportedOperationException()
    override fun createProgressBar() = throw UnsupportedOperationException()
    override fun createSpinner() = throw UnsupportedOperationException()
    override fun createPopover() = throw UnsupportedOperationException()
    override fun createDialogWindow() = throw UnsupportedOperationException()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = throw UnsupportedOperationException()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = throw UnsupportedOperationException()
    override fun createLazyList() = throw UnsupportedOperationException()
    override fun createLazyGrid() = throw UnsupportedOperationException()
    override fun createTreeView() = throw UnsupportedOperationException()
    override fun createPermissionManager(): PermissionManagerNativeImpl = throw UnsupportedOperationException()
    override fun createSystemTray(): SystemTrayNativeImpl = throw UnsupportedOperationException()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = throw UnsupportedOperationException()
}

private class Wave9CanvasNativeImpl(
    private val vk: VKContext
) : AbstractCanvasNativeImpl<Any, VKContext> {
    override val nativeWidget: Any = Any()
    override val componentClassPrefix: String = "w9-canvas"
    private var cls = ""
    private var visible = true
    private var enabled = true
    private var tip: String? = null
    override var isDisposed: Boolean = false
    var vblankLoop = false

    override fun getRenderingContext(): VKContext = vk
    override fun setVBlankLoopActive(active: Boolean, onVBlankFrame: (explicitTimestampMs: Double?) -> Unit) {
        vblankLoop = active
    }
    override fun requestSingleRender() {}
    override fun setPointerEventsPassThrough(passThrough: Boolean) {}
    override fun getSurfaceWidth(): Int = 16
    override fun getSurfaceHeight(): Int = 16
    override fun getDevicePixelRatio(): Float = 1f
    override fun captureFrameToRgba(): ByteArray = ByteArray(16 * 16 * 4) { 100 }
    override fun captureFrameToJpeg(quality: Int): ByteArray = ByteArray(4) { 1 }
    override fun setClass(className: String) { cls = className }
    override fun getClass(): String = cls
    override fun addClass(className: String) {}
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = false
    override fun setVisible(visible: Boolean) { this.visible = visible }
    override fun isVisible(): Boolean = visible
    override fun setEnabled(enabled: Boolean) { this.enabled = enabled }
    override fun isEnabled(): Boolean = enabled
    override fun setTooltipText(tooltip: String?) { tip = tooltip }
    override fun getTooltipText(): String? = tip
    override fun getBounds(): Rect = Rect(0f, 0f, 16f, 16f)
    override fun applyComputedStyle(style: ComputedStyle) {}
    override fun setOnClick(listener: (() -> Unit)?) {}
    override fun setOnDoubleClick(listener: (() -> Unit)?) {}
    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {}
    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {}
    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {}
    override fun dispose() { isDisposed = true }
}

private class Wave9TestCanvas(
    private val ctx: VKContext?,
    private val nativeImplOverride: AbstractCanvasNativeImpl<Any, VKContext>? = null
) : AbstractCanvas<VKContext>() {
    init {
        if (nativeImplOverride != null) ensureNativeImpl()
    }
    override fun resolveActiveFactory(): NativeFactory? =
        if (nativeImplOverride != null) Wave9DummyNativeFactory else super.resolveActiveFactory()
    override fun createNativeImpl(factory: NativeFactory): NativeImpl<*> =
        nativeImplOverride ?: throw UnsupportedOperationException()
    override fun resolveRenderingContext(): VKContext? = ctx
}

@JestSuite
val wave9GpuCommonSuite: JestSuiteNode = jestSuite("Wave9GpuCommonTest") {

    it("covers VKContext.DefaultImpls, GLContext.DefaultImpls, and GpuOffscreenContext.DefaultImpls") {
        val vk: VKContext = Wave9MinimalVKContext()
        expect(vk.backendType).toEqual(GpuBackendType.VULKAN)
        expect(vk.acceleration).toEqual(vk.contextInfo.acceleration)
        vk.beginRenderPass()
        vk.setViewport(0f, 0f, 16f, 16f)
        val buf = vk.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE)))
        vk.writeBuffer(buf, byteArrayOf(1, 2, 3, 4))
        vk.writeBuffer(buf, floatArrayOf(1f))
        val tex = vk.createTexture(VKTextureDescriptor(4, 4, VKTextureFormat.RGBA8_UNORM))
        vk.createSampler()
        vk.createRenderTarget(4, 4)
        vk.bindVertexBuffer(buf)
        vk.bindIndexBuffer(buf)
        vk.draw(3)
        vk.drawIndexed(3)
        vk.destroyComputePipeline(com.nexustools.genericui.component.media.VKComputePipeline(1L))
        vk.computeMemoryBarrier()
        vk.endComputePass()
        vk.flushAndWaitCompute()
        expect((vk as Wave9MinimalVKContext).waitIdleCount).toEqual(1)

        val pipeDesc = VKComputePipelineDescriptor(vk.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE)))
        val bg = vk.createBindGroup(VKBindGroupDescriptor(emptyList()))
        var threwCount = 0
        try { vk.createComputePipeline(pipeDesc) } catch (_: IllegalStateException) { threwCount++ }
        try { vk.beginComputePass() } catch (_: IllegalStateException) { threwCount++ }
        try { vk.bindComputePipeline(com.nexustools.genericui.component.media.VKComputePipeline(1L)) } catch (_: IllegalStateException) { threwCount++ }
        try { vk.bindComputeGroup(0, bg) } catch (_: IllegalStateException) { threwCount++ }
        try { vk.pushComputeConstants(0, byteArrayOf(1)) } catch (_: IllegalStateException) { threwCount++ }
        try { vk.dispatchCompute(1) } catch (_: IllegalStateException) { threwCount++ }
        try { vk.dispatchComputeIndirect(buf) } catch (_: IllegalStateException) { threwCount++ }
        try { vk.copyBuffer(buf, 0L, buf, 0L, 4L) } catch (_: IllegalStateException) { threwCount++ }
        try { vk.fillBuffer(buf, 0L, 4L, 0) } catch (_: IllegalStateException) { threwCount++ }
        try { vk.readBufferBytes(buf, byteLength = 4) } catch (_: IllegalStateException) { threwCount++ }
        expect(threwCount).toEqual(10)

        val floatBits = 2.5f.toRawBits()
        val raw = byteArrayOf(
            (floatBits and 0xFF).toByte(),
            ((floatBits ushr 8) and 0xFF).toByte(),
            ((floatBits ushr 16) and 0xFF).toByte(),
            ((floatBits ushr 24) and 0xFF).toByte()
        )
        val rbVk: VKContext = Wave9ReadbackVKContext(raw)
        expect(rbVk.readBufferFloats(buf, floatCount = 1)[0]).toEqual(2.5f)
        expect(rbVk.readBufferInts(buf, intCount = 1)[0]).toEqual(floatBits)
        expect(tex.width).toEqual(4)

        // GLContext.DefaultImpls
        val gl: GLContext = Wave9MinimalGLContext()
        expect(gl.backendType).toEqual(GpuBackendType.OPENGL_ES)
        expect(gl.acceleration).toEqual(gl.contextInfo.acceleration)
        gl.blendEquation()
        gl.createShader(GpuShaderStageSource(ShaderType.VERTEX, glslEs300Source = "es300"))
        expect((gl as Wave9MinimalGLContext).lastShaderSource).toEqual("es300")
        gl.createShader(GpuShaderStageSource(ShaderType.FRAGMENT, glsl450Source = "v450"))
        expect(gl.lastShaderSource).toEqual("v450")
        val prog = gl.createProgram(GLShader(1, ShaderType.VERTEX), GLShader(2, ShaderType.FRAGMENT))
        expect(gl.getUniformBlockIndex(prog, "U")).toEqual(0)
        gl.uniformBlockBinding(prog, 0, 0)
        gl.bindBufferBase(GLBufferTarget.UNIFORM_BUFFER, 0, null)
        gl.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT0, GLTextureTarget.TEXTURE_2D, gl.createTexture())
        expect(gl.checkFramebufferStatus()).toEqual(GLFramebufferStatus.COMPLETE)
        expect(gl.readPixels(0, 0, 2, 2).size).toEqual(16)

        // GpuOffscreenContext.DefaultImpls
        val offNoCtx: GpuOffscreenContext = Wave9MinimalGpuOffscreenContext()
        expect(offNoCtx.graphicsExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
        expect(offNoCtx.computeExecutionMode).toEqual(GpuExecutionMode.UNAVAILABLE)
        expect(offNoCtx.isHardwareGraphics).toBe(false)
        expect(offNoCtx.isHardwareCompute).toBe(false)
        expect(offNoCtx.computeCapabilities.computeSupported).toBe(false)
        expect(offNoCtx.createEmptyTexture(8, 8).width).toEqual(8)

        val offWithGl: GpuOffscreenContext = Wave9MinimalGpuOffscreenContext(GpuBackendType.OPENGL_ES, glContext = gl)
        expect(offWithGl.graphicsExecutionMode).toEqual(GpuExecutionMode.HARDWARE)
        expect(offWithGl.isHardwareGraphics).toBe(true)

        val offWithVk: GpuOffscreenContext = Wave9MinimalGpuOffscreenContext(GpuBackendType.VULKAN, vkContext = vk)
        expect(offWithVk.computeCapabilities.computeSupported).toBe(false)

        var offThrew = 0
        try { offNoCtx.createComputeProgram(ByteArray(4)) } catch (_: IllegalStateException) { offThrew++ }
        try { offNoCtx.createComputeProgramFromGlsl("void main(){}") } catch (_: IllegalStateException) { offThrew++ }
        try { offNoCtx.dispatchCompute(GpuShaderProgram(1L, "", "", GpuShaderStage.COMPUTE, GpuBackendType.VULKAN), emptyMap(), groupX = 1) } catch (_: IllegalStateException) { offThrew++ }
        try { offNoCtx.downloadBufferBytes(GpuBuffer(1L, 4L, GpuBufferUsage.STORAGE, GpuBackendType.VULKAN), byteLength = 4) } catch (_: IllegalStateException) { offThrew++ }
        expect(offThrew).toEqual(4)

        val rbOff: GpuOffscreenContext = Wave9ReadbackGpuOffscreenContext(raw)
        expect(rbOff.downloadBufferFloats(GpuBuffer(1L, 4L, GpuBufferUsage.STORAGE, GpuBackendType.VULKAN), floatCount = 1)[0]).toEqual(2.5f)
    }

    it("covers GpuDevice, GpuDoubleBufferedSurface, VBlankWatcher, VBlankApplicationExtensions, and AbstractCanvas") {
        GpuDevice.resetProviders()
        VBlankWatcher.reset()
        try {
            GpuDevice.ensureDefaultSystemProvidersInstalled(enableVulkan = true, enableOpenGlEs = false)
            val glFallback = GpuDevice.acquireOffscreenContext(preferVulkan = false)
            expect(glFallback.backendType).toEqual(GpuBackendType.VULKAN)

            GpuDevice.resetProviders()
            GpuDevice.ensureDefaultSystemProvidersInstalled(enableVulkan = false, enableOpenGlEs = true)
            val glesCtx = GpuDevice.acquireOffscreenContext(preferVulkan = false)
            expect(glesCtx.backendType).toEqual(GpuBackendType.OPENGL_ES)
            expect(glesCtx.vkContext).toBeNull()
            expect(glesCtx.computeExecutionMode).toEqual(GpuExecutionMode.UNAVAILABLE)
            expect(glesCtx.computeCapabilities.computeSupported).toBe(false)

            // GpuDoubleBufferedSurface partial clear, ensureFrontBgraBuffer, presentFront* dirty paths
            val surf = GpuDoubleBufferedSurface(width = 8, height = 8, gpuContext = glesCtx)
            expect(surf.ensureFrontBgraBuffer().size).toEqual(8 * 8 * 4)
            surf.clearBackBuffer(1, 1, 5, 5, RgbaColor(10, 20, 30, 255))
            expect(surf.presentFrontImageBuffer().width).toEqual(8)
            surf.clearBackBuffer(0, 0, 8, 8, RgbaColor(40, 50, 60, 255))
            expect(surf.presentFrontRgbaBytes()[0]).toEqual(40.toByte())
            surf.clearBackBuffer(0, 0, 8, 8, RgbaColor(70, 80, 90, 255))
            expect(surf.presentFrontBgraBytes()[0]).toEqual(90.toByte())
            surf.dispose()

            // VBlankWatcher & VBlankApplicationExtensions
            var activeStates = 0
            VBlankWatcher.onActiveStateChanged = { activeStates++ }
            val app = Application(title = "W9VBlank")
            val appSub = app.watchVBlank(VBlankFrameListener { _, _, _ -> })
            expect(appSub.isActive).toBe(true)
            VBlankWatcher.stepFrame(16.0)
            VBlankWatcher.reset()
            expect(activeStates >= 1).toBe(true)
            VBlankWatcher.onActiveStateChanged = null

            // AbstractCanvas edge paths (null context, active loop dispose, native JPEG fallback)
            val nullCtxCanvas = Wave9TestCanvas(ctx = null)
            nullCtxCanvas.registerVBlankRender { _, _, _, _ -> }
            nullCtxCanvas.dispatchVBlankFrame(10.0)
            nullCtxCanvas.dispose()

            val vkNative = Wave9CanvasNativeImpl(Wave9MinimalVKContext())
            val nativeCanvas = Wave9TestCanvas(ctx = Wave9MinimalVKContext(), nativeImplOverride = vkNative)
            nativeCanvas.pointerEventsPassThrough = true
            expect(nativeCanvas.pointerEventsPassThrough).toBe(true)
            nativeCanvas.registerVBlankRender { _, _, _, _ -> }
            expect(vkNative.vblankLoop).toBe(true)
            expect(nativeCanvas.captureJpegBytes(85).isNotEmpty()).toBe(true)
            nativeCanvas.dispose()
            expect(vkNative.vblankLoop).toBe(false)
        } finally {
            VBlankWatcher.onActiveStateChanged = null
            VBlankWatcher.reset()
            GpuDevice.resetProviders()
        }
    }

    it("covers DesktopGLContextImpl and DesktopVKContextImpl remaining branches") {
        // DesktopGLContextImpl
        val gl = DesktopGLContextImpl(initialWidth = 8, initialHeight = 8)
        expect(gl.viewportX).toEqual(0)
        expect(gl.viewportY).toEqual(0)
        expect(gl.clearR).toEqual(0f)
        expect(gl.clearG).toEqual(0f)
        expect(gl.clearB).toEqual(0f)
        expect(gl.clearStencilValue).toEqual(0)

        // Generate mipmaps + MIRRORED_REPEAT + LINEAR_MIPMAP_LINEAR + NEAREST_MIPMAP_NEAREST
        val tex = gl.createTexture()
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        gl.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 8, 8, ByteArray(8 * 8 * 4) { 150.toByte() })
        gl.generateMipmap(GLTextureTarget.TEXTURE_2D)
        gl.texParameters(
            GLTextureTarget.TEXTURE_2D,
            GLTextureParameters(
                minFilter = GLTextureFilter.LINEAR_MIPMAP_LINEAR,
                magFilter = GLTextureFilter.NEAREST,
                wrapS = GLTextureWrap.MIRRORED_REPEAT,
                wrapT = GLTextureWrap.MIRRORED_REPEAT
            )
        )

        // FBO with DEPTH_ATTACHMENT + checkFramebufferStatus on unknown FBO
        val fbo = gl.createFramebuffer()
        gl.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, fbo)
        val depthTex = gl.createTexture()
        gl.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.DEPTH_ATTACHMENT, GLTextureTarget.TEXTURE_2D, depthTex, 0)
        expect(gl.checkFramebufferStatus(GLFramebufferTarget.FRAMEBUFFER)).toEqual(GLFramebufferStatus.COMPLETE)
        gl.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, GLFramebuffer(9999))
        expect(gl.checkFramebufferStatus(GLFramebufferTarget.FRAMEBUFFER)).toEqual(GLFramebufferStatus.INCOMPLETE_MISSING_ATTACHMENT)
        gl.bindFramebuffer(GLFramebufferTarget.FRAMEBUFFER, null)

        // Literal vec4 shader with uModelMatrix/uViewMatrix & drawArraysInstanced / drawElementsInstanced
        val vs = gl.createShader(
            ShaderType.VERTEX,
            "attribute vec3 aPosition; void main() { gl_Position = vec4(aPosition, 1.0); }"
        )
        val fs = gl.createShader(
            ShaderType.FRAGMENT,
            "void main() { gl_FragColor = vec4(0.2, 0.4, 0.6, 0.8); }"
        )
        val prog = gl.createProgram(vs, fs)
        gl.useProgram(prog)
        val vbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, vbo)
        // Inverted quad + triangle to trigger instanced draw & vertex shading
        gl.bufferData(
            GLBufferTarget.ARRAY_BUFFER,
            floatArrayOf(-1f, 1f, 0f, 1f, 1f, 0f, -1f, -1f, 0f, 1f, -1f, 0f),
            GLBufferUsage.STATIC_DRAW
        )
        val posLoc = gl.getAttribLocation(prog, "aPosition")
        gl.enableVertexAttribArray(posLoc)
        gl.vertexAttribPointer(GLVertexAttribLayout(posLoc, 3, GLDataType.FLOAT, false, 12, 0))
        gl.drawArraysInstanced(GLPrimitive.TRIANGLES, 0, 3, 1)

        val ibo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ELEMENT_ARRAY_BUFFER, ibo)
        gl.bufferData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, intArrayOf(0, 1, 2), GLBufferUsage.STATIC_DRAW)
        gl.drawElementsInstanced(GLPrimitive.TRIANGLES, 3, GLIndexType.UNSIGNED_INT, 0, 1)

        // Warp quad with flipped Y & X order (topL.screenY > botL.screenY, topL.screenX > topR.screenX)
        val vsWarp = gl.createShader(ShaderType.VERTEX, "layout(location = 0) in vec2 aPos; layout(location = 1) in vec2 aUv; void main() { gl_Position = vec4(aPos, 0.0, 1.0); }")
        val fsWarp = gl.createShader(ShaderType.FRAGMENT, "uniform float uDecay; void main() { gl_FragColor = texture2D(uTex, vUv) * uDecay; }")
        val warpProg = gl.createProgram(vsWarp, fsWarp)
        gl.useProgram(warpProg)
        gl.uniform1f(gl.getUniformLocation(warpProg, "uDecay")!!, 0.9f)
        gl.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        val warpVbo = gl.createBuffer()
        gl.bindBuffer(GLBufferTarget.ARRAY_BUFFER, warpVbo)
        // Flipped quad order: top-right (1,-1), top-left (-1,-1), bottom-right (1,1), bottom-left (-1,1)
        gl.bufferData(
            GLBufferTarget.ARRAY_BUFFER,
            floatArrayOf(
                1f, -1f, 1f, 0f,
                -1f, -1f, 0f, 0f,
                1f, 1f, 1f, 1f,
                1f, 1f, 1f, 1f,
                -1f, -1f, 0f, 0f,
                -1f, 1f, 0f, 1f
            ),
            GLBufferUsage.STATIC_DRAW
        )
        gl.enableVertexAttribArray(0)
        gl.vertexAttribPointer(GLVertexAttribLayout(0, 2, GLDataType.FLOAT, false, 16, 0))
        gl.enableVertexAttribArray(1)
        gl.vertexAttribPointer(GLVertexAttribLayout(1, 2, GLDataType.FLOAT, false, 16, 8))
        gl.drawArrays(GLPrimitive.TRIANGLES, 0, 6)

        // DesktopVKContextImpl
        val vk = DesktopVKContextImpl(initialWidth = 8, initialHeight = 8)
        val vkBuf = vk.createBuffer(VKBufferDescriptor(4L, setOf(VKBufferUsage.VERTEX)))
        vk.writeBuffer(vkBuf, byteArrayOf(1, 2, 3, 4), offsetBytes = 8L) // grows rec.bytes
        vk.writeBuffer(vkBuf, floatArrayOf(1f, 2f), offsetBytes = 0L)
        val vkTex = vk.createTexture(VKTextureDescriptor(8, 8, VKTextureFormat.RGBA8_UNORM, setOf(VKTextureUsage.SAMPLED)), null)
        vk.writeTexture(vkTex, 8, 8, ByteArray(8 * 8 * 4) { 120 })
        val vkSampler = vk.createSampler(VKSamplerDescriptor(magFilter = VKFilter.NEAREST, addressModeU = VKAddressMode.REPEAT))
        val vkVs = vk.createShaderModule(GpuShaderStageSource(ShaderType.VERTEX, glsl450Source = "void main(){}"))
        val vkFs = vk.createShaderModule(GpuShaderStageSource(ShaderType.FRAGMENT, glsl450Source = "void main(){}"))
        val vkLayout = VKVertexLayout(16, listOf(VKVertexAttribute(0, 2, 0), VKVertexAttribute(1, 2, 8)))
        val vkPipe = vk.createRenderPipeline(
            VKRenderPipelineDescriptor(
                vkVs,
                vkFs,
                vkLayout,
                topology = VKPrimitiveTopology.TRIANGLE_LIST,
                blend = VKBlendState(enabled = true, srcColorFactor = GLBlendFactor.SRC_ALPHA, dstColorFactor = GLBlendFactor.ONE_MINUS_SRC_ALPHA)
            )
        )
        val vkBg = vk.createBindGroup(VKBindGroupDescriptor(listOf(VKBindGroupEntry(0, texture = vkTex, sampler = vkSampler))))
        vk.beginRenderPass(VKRenderPassDescriptor(loadOp = VKLoadOp.CLEAR, clearColor = RgbaColor(10, 20, 30, 255)))
        vk.bindPipeline(vkPipe)
        vk.setBindGroup(0, vkBg)
        // Fullscreen 6-vertex draw without vertex buffer (exercises indices 3, 4, 5)
        vk.draw(6)
        // Flipped warp quad
        val vkWarpVbo = vk.createBuffer(VKBufferDescriptor(96L, setOf(VKBufferUsage.VERTEX)))
        vk.writeBuffer(
            vkWarpVbo,
            floatArrayOf(
                1f, -1f, 1f, 0f,
                -1f, -1f, 0f, 0f,
                1f, 1f, 1f, 1f,
                1f, 1f, 1f, 1f,
                -1f, -1f, 0f, 0f,
                -1f, 1f, 0f, 1f
            )
        )
        vk.bindVertexBuffer(vkWarpVbo, 0, 0L)
        vk.pushConstants(vkPipe, floatArrayOf(0.95f, 1.0f))
        vk.draw(6)
        vk.endRenderPass()
        vk.waitIdle()
    }
}
