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
import com.nexustools.genericui.component.media.VKApiVersion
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
import com.nexustools.genericui.component.media.VKComputeCapabilities
import com.nexustools.genericui.component.media.VKComputePipeline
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
import com.nexustools.genericui.component.media.VKVertexAttribute
import com.nexustools.genericui.component.media.VKVertexLayout
import com.nexustools.genericui.component.media.VBlankRenderCallback
import com.nexustools.genericui.component.media.VBlankTimer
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
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private object TestCanvasDummyFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "test-canvas-factory"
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

private class TestHeadlessCanvas(
    private val context: VKContext,
    private val nativeOverride: AbstractCanvasNativeImpl<Any, VKContext>? = null
) : AbstractCanvas<VKContext>() {
    init {
        if (nativeOverride != null) {
            ensureNativeImpl()
        }
    }

    override fun resolveActiveFactory(): NativeFactory? =
        if (nativeOverride != null) TestCanvasDummyFactory else super.resolveActiveFactory()

    override fun createNativeImpl(factory: NativeFactory): NativeImpl<*> =
        nativeOverride ?: throw UnsupportedOperationException("headless test canvas")

    override fun resolveRenderingContext(): VKContext? =
        nativeOverride?.getRenderingContext() ?: context

    fun triggerSyncToNative() {
        syncStateToNative()
    }
}

private class TestCanvasNativeImpl(
    private val context: VKContext
) : AbstractCanvasNativeImpl<Any, VKContext> {
    override val nativeWidget: Any = Any()
    override val componentClassPrefix: String = "test-canvas"
    private var classStr: String = ""
    private var visible = true
    private var enabled = true
    private var tooltip: String? = null
    private var disposed = false
    override val isDisposed: Boolean get() = disposed

    var vblankLoopActive = false
    var vblankHandler: ((Double?) -> Unit)? = null
    var singleRenderRequests = 0
    var lastPassThrough = false

    override fun getRenderingContext(): VKContext = context
    override fun setVBlankLoopActive(active: Boolean, onVBlankFrame: (explicitTimestampMs: Double?) -> Unit) {
        vblankLoopActive = active
        vblankHandler = if (active) onVBlankFrame else null
    }
    override fun requestSingleRender() {
        singleRenderRequests++
        vblankHandler?.invoke(42.0)
    }
    override fun setPointerEventsPassThrough(passThrough: Boolean) {
        lastPassThrough = passThrough
    }
    override fun getSurfaceWidth(): Int = 320
    override fun getSurfaceHeight(): Int = 240
    override fun getDevicePixelRatio(): Float = 2.0f
    override fun captureFrameToRgba(): ByteArray = ByteArray(4) { 9 }
    override fun captureFrameToJpeg(quality: Int): ByteArray = ByteArray(4) { 1 }
    override fun setClass(className: String) { classStr = className }
    override fun getClass(): String = classStr
    override fun addClass(className: String) { classStr = "$classStr $className".trim() }
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = className in getClasses()
    override fun setVisible(visible: Boolean) { this.visible = visible }
    override fun isVisible(): Boolean = visible
    override fun setEnabled(enabled: Boolean) { this.enabled = enabled }
    override fun isEnabled(): Boolean = enabled
    override fun setTooltipText(tooltip: String?) { this.tooltip = tooltip }
    override fun getTooltipText(): String? = tooltip
    override fun getBounds(): Rect = Rect(0f, 0f, 320f, 240f)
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
    override fun dispose() { disposed = true }
}

private open class MinimalGpuOffscreenContext : GpuOffscreenContext {
    override val backendType: GpuBackendType = GpuBackendType.OPENGL_ES
    override val deviceName: String = "MinimalStub"
    override val apiVersion: String = "1.0"
    override val vkContext: VKContext? = null
    override val glContext: GLContext? = null
    override fun uploadTexture(imageBuffer: ImageBuffer): GpuTexture = GpuTexture(1L, imageBuffer.width, imageBuffer.height)
    override fun updateTexture(texture: GpuTexture, imageBuffer: ImageBuffer) {}
    override fun createEmptyTexture(width: Int, height: Int, pixelFormat: PixelFormat): GpuTexture =
        GpuTexture(1L, width, height, pixelFormat)
    override fun downloadTexture(texture: GpuTexture): ImageBuffer = ImageBuffer(texture.width, texture.height, PixelFormat.RGBA_8888)
    override fun destroyTexture(texture: GpuTexture) {}
    override fun createBuffer(sizeBytes: Long, usage: GpuBufferUsage): GpuBuffer = GpuBuffer(1L, sizeBytes, usage)
    override fun uploadBufferFloats(buffer: GpuBuffer, data: FloatArray) {}
    override fun destroyBuffer(buffer: GpuBuffer) {}
    override fun compileComputeOrFragmentKernel(vulkanGlsl450: String, gles300Shader: String): GpuShaderProgram =
        GpuShaderProgram(1L, vulkanGlsl450, gles300Shader)
    override fun destroyShaderProgram(program: GpuShaderProgram) {}
    override fun dispatchImageKernel(program: GpuShaderProgram, inputs: List<GpuTexture>, output: GpuTexture, uniforms: FloatArray) {}
}

private class MinimalReadableGpuOffscreenContext : MinimalGpuOffscreenContext() {
    override fun downloadBufferBytes(buffer: GpuBuffer, offset: Long, byteLength: Int): ByteArray {
        val values = floatArrayOf(1.5f, -2.25f)
        val out = ByteArray(byteLength)
        for (i in values.indices) {
            val bits = values[i].toRawBits()
            val base = i * 4
            if (base + 3 < byteLength) {
                out[base] = (bits and 0xFF).toByte()
                out[base + 1] = ((bits ushr 8) and 0xFF).toByte()
                out[base + 2] = ((bits ushr 16) and 0xFF).toByte()
                out[base + 3] = ((bits ushr 24) and 0xFF).toByte()
            }
        }
        return out
    }
}

private class MinimalVKContext : VKContext {
    override val contextInfo: VKContextInfo = VKContextInfo(
        backend = VKBackendKind.WEBGPU,
        deviceName = "MinimalVK",
        deviceType = VKDeviceType.VIRTUAL_GPU,
        acceleration = GpuAcceleration.SOFTWARE
    )
    override val swapchainWidth: Int = 10
    override val swapchainHeight: Int = 10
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

private class MinimalGLContext : GLContext {
    override val contextInfo: GLContextInfo = GLContextInfo(
        backend = GLBackendKind.WEBGL2,
        renderer = "MinimalGL",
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
    override fun getUniformLocation(program: GLProgram, name: String): GLUniformLocation? = GLUniformLocation(1, name)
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

@JestSuite
val gpuCoverageDeepSuite: JestSuiteNode = jestSuite("GpuCoverageDeepTest") {

    it("VBlankTimer, VBlankWatcher, and AbstractCanvas exercise headless and native VBlank lifecycle") {
        VBlankWatcher.reset()
        try {
            val timer = VBlankTimer(maxDeltaMsClamp = 50.0)
            val (d0, e0) = timer.stepFrame(1000.0)
            expect(d0).toEqual(0.0)
            expect(e0).toEqual(0.0)
            val (d1, e1) = timer.stepFrame(1016.0)
            expect(d1).toEqual(16.0)
            expect(e1).toEqual(16.0)
            expect(timer.frameNumber).toEqual(1L)
            expect(timer.lastDeltaMs).toEqual(16.0)
            expect(timer.totalElapsedMs).toEqual(16.0)
            val (d2, _) = timer.stepFrame(2000.0) // clamped to 50.0
            expect(d2).toEqual(50.0)
            expect(timer.smoothedFps > 0.0).toBe(true)
            timer.stepFrame(null)
            timer.reset()
            expect(timer.frameNumber).toEqual(0L)

            val activeChanges = mutableListOf<Boolean>()
            VBlankWatcher.onActiveStateChanged = { activeChanges.add(it) }

            // Empty stepFrame
            VBlankWatcher.stepFrame(100.0)
            expect(VBlankWatcher.hasActiveWatchers).toBe(false)

            var listenerCalls = 0
            val sub = VBlankWatcher.watch(VBlankFrameListener { _, _, _ ->
                listenerCalls++
                VBlankWatcher.doAtEndOfCurrentVBlank { listenerCalls += 10 }
            })
            expect(sub.isActive).toBe(true)
            expect(VBlankWatcher.hasActiveWatchers).toBe(true)
            expect(VBlankWatcher.isAnimatorWatchActive).toBe(true)

            var oneShotCalls = 0
            VBlankWatcher.requestNextVBlank { _, _, _ -> oneShotCalls++ }
            VBlankWatcher.notifySurfaceDirty { oneShotCalls += 100 }
            VBlankWatcher.stepFrame(10.0)
            expect(listenerCalls).toEqual(11)
            expect(oneShotCalls).toEqual(101)

            // Pause/resume/dispose + withVBlankCallbackScope
            sub.pause()
            expect(sub.isActive).toBe(false)
            sub.resume()
            expect(sub.isActive).toBe(true)
            val scoped = VBlankWatcher.withVBlankCallbackScope {
                var endRan = false
                VBlankWatcher.notifySurfaceDirty { endRan = true }
                expect(VBlankWatcher.isInVBlankCallback).toBe(true)
                endRan
            }
            expect(scoped).toBe(false) // deferred until scope exit
            expect(VBlankWatcher.isInVBlankCallback).toBe(false)
            sub.dispose()
            expect(sub.isActive).toBe(false)

            // Headless AbstractCanvas driven by VBlankWatcher.stepFrame
            val vkCtx = DesktopVKContextImpl(initialWidth = 8, initialHeight = 8)
            val headlessCanvas = TestHeadlessCanvas(vkCtx)
            headlessCanvas.style.width = CssLength.px(120)
            headlessCanvas.style.height = CssLength.px(90)
            expect(headlessCanvas.surfaceWidth).toEqual(120)
            expect(headlessCanvas.surfaceHeight).toEqual(90)
            expect(headlessCanvas.devicePixelRatio).toEqual(1f)
            expect(headlessCanvas.captureRgbaBytes().size).toEqual(0)
            expect(headlessCanvas.captureJpegBytes().size).toEqual(0)

            var canvasRenders = 0
            val cSub = headlessCanvas.registerVBlankRender(VBlankRenderCallback { _, _, _, _ ->
                canvasRenders++
            })
            expect(cSub.isActive).toBe(true)
            headlessCanvas.requestRender()
            expect(canvasRenders).toEqual(1)
            VBlankWatcher.stepFrame(20.0)
            expect(canvasRenders).toEqual(2)
            expect(headlessCanvas.lastFrameDeltaMs >= 0.0).toBe(true)
            expect(headlessCanvas.currentFps > 0.0).toBe(true)
            cSub.pause()
            cSub.resume()
            cSub.dispose()
            headlessCanvas.dispose()

            // Native-backed AbstractCanvas
            val nativeImpl = TestCanvasNativeImpl(vkCtx)
            val nativeCanvas = TestHeadlessCanvas(vkCtx, nativeImpl)
            nativeCanvas.pointerEventsPassThrough = true
            expect(nativeImpl.lastPassThrough).toBe(true)
            expect(nativeCanvas.surfaceWidth).toEqual(320)
            expect(nativeCanvas.surfaceHeight).toEqual(240)
            expect(nativeCanvas.devicePixelRatio).toEqual(2.0f)
            expect(nativeCanvas.captureRgbaBytes().size).toEqual(4)
            nativeCanvas.captureJpegBytes(75)
            val nSub = nativeCanvas.registerVBlankRender(VBlankRenderCallback { _, _, _, _ -> canvasRenders++ })
            expect(nativeImpl.vblankLoopActive).toBe(true)
            nativeCanvas.requestRender()
            expect(nativeImpl.singleRenderRequests).toEqual(1)
            nativeCanvas.triggerSyncToNative()
            nSub.dispose()
            expect(nativeImpl.vblankLoopActive).toBe(false)
            nativeCanvas.dispose()

            expect(activeChanges.isNotEmpty()).toBe(true)
        } finally {
            VBlankWatcher.onActiveStateChanged = null
            VBlankWatcher.reset()
        }
    }

    it("GpuDevice, GpuOffscreenContext defaults, GpuDoubleBufferedSurface, and SoftwareVulkanComputeContext SPIR-V detection") {
        GpuDevice.resetProviders()
        try {
            // MinimalGpuOffscreenContext default interface implementations
            val stub = MinimalGpuOffscreenContext()
            expect(stub.graphicsExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
            expect(stub.computeExecutionMode).toEqual(GpuExecutionMode.UNAVAILABLE)
            expect(stub.isHardwareGraphics).toBe(false)
            expect(stub.isHardwareCompute).toBe(false)
            expect(stub.computeCapabilities.computeSupported).toBe(false)
            val emptyTex = stub.createEmptyTexture(4, 4)
            expect(emptyTex.width).toEqual(4)

            var exCount = 0
            try {
                stub.downloadBufferFloats(GpuBuffer(1L, 16L, GpuBufferUsage.STORAGE), 0L, 0)
            } catch (e: RuntimeException) {
                expect(e is UnsupportedOperationException || e is IllegalStateException).toBe(true)
                exCount++
            }
            try { stub.createComputeProgram(ByteArray(0)) } catch (e: RuntimeException) {
                expect(e is UnsupportedOperationException || e is IllegalStateException).toBe(true)
                exCount++
            }
            try { stub.createComputeProgramFromGlsl("") } catch (e: RuntimeException) {
                expect(e is UnsupportedOperationException || e is IllegalStateException).toBe(true)
                exCount++
            }
            try { stub.dispatchCompute(GpuShaderProgram(1L, "", ""), emptyMap(), null, 1) } catch (e: RuntimeException) {
                expect(e is UnsupportedOperationException || e is IllegalStateException).toBe(true)
                exCount++
            }
            try { stub.downloadBufferBytes(GpuBuffer(1L, 4L, GpuBufferUsage.STORAGE), 0L, 4) } catch (e: RuntimeException) {
                expect(e is UnsupportedOperationException || e is IllegalStateException).toBe(true)
                exCount++
            }
            expect(exCount).toEqual(5)

            val readable = MinimalReadableGpuOffscreenContext()
            val decoded = readable.downloadBufferFloats(GpuBuffer(1L, 8L, GpuBufferUsage.STORAGE), 0L, 2)
            expect(decoded.toList()).toEqual(listOf(1.5f, -2.25f))

            // GpuDevice provider resolution and fallback ordering
            expect(GpuDevice.hasProvider()).toBe(false)
            GpuDevice.ensureDefaultSystemProvidersInstalled(enableVulkan = false, enableOpenGlEs = true)
            expect(GpuDevice.hasProvider()).toBe(true)
            val glesCtx = GpuDevice.acquireOffscreenContext(preferVulkan = false)
            expect(glesCtx.backendType).toEqual(GpuBackendType.OPENGL_ES)
            expect(glesCtx.computeExecutionMode).toEqual(GpuExecutionMode.UNAVAILABLE)
            GpuDevice.clearProvider()

            GpuDevice.ensureDefaultSystemProvidersInstalled(enableVulkan = true, enableOpenGlEs = false)
            expect(GpuDevice.activeBackendType).toEqual(GpuBackendType.VULKAN)
            val vkFallback = GpuDevice.acquireOffscreenContext(128, 64, preferVulkan = false)
            expect(vkFallback.backendType).toEqual(GpuBackendType.VULKAN)
            expect(vkFallback.graphicsExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
            expect(vkFallback.computeExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)

            // Exercise Vulkan software fallback context compute + buffer + texture methods
            val emptyTex2 = vkFallback.createEmptyTexture(4, 4)
            vkFallback.updateTexture(emptyTex2, ImageBuffer(4, 4, PixelFormat.RGBA_8888))
            val b0 = vkFallback.createBuffer(16L, GpuBufferUsage.STORAGE)
            val b1 = vkFallback.createBuffer(16L, GpuBufferUsage.STORAGE)
            val b2 = vkFallback.createBuffer(16L, GpuBufferUsage.STORAGE)
            vkFallback.uploadBufferFloats(b0, floatArrayOf(1f, 2f, 3f, 4f))
            vkFallback.uploadBufferFloats(b1, floatArrayOf(10f, 20f, 30f, 40f))
            val spvProg = vkFallback.createComputeProgram(GpuTestComputeSpirv.AXPY_SPIRV)
            vkFallback.dispatchCompute(
                spvProg,
                mapOf(0 to b0, 1 to b1, 2 to b2),
                GpuTestComputeSpirv.axpyPushConstants(2f, 4),
                1, 1, 1
            )
            val outFloats = vkFallback.downloadBufferFloats(b2, 0L, 4)
            expect(outFloats.toList()).toEqual(listOf(12f, 24f, 36f, 48f))
            val glslProg = vkFallback.createComputeProgramFromGlsl(GpuTestComputeSpirv.AXPY_GLSL, "axpy-glsl")
            vkFallback.destroyShaderProgram(spvProg)
            vkFallback.destroyShaderProgram(glslProg)
            vkFallback.destroyBuffer(b0)
            vkFallback.destroyBuffer(b1)
            vkFallback.destroyBuffer(b2)
            vkFallback.destroyTexture(emptyTex2)

            // Custom factory registration
            GpuDevice.registerProvider { _, _, _ -> stub }
            expect(GpuDevice.acquireOffscreenContext(32, 32, true).deviceName).toEqual("MinimalStub")
            GpuDevice.resetProviders()

            // GpuDoubleBufferedSurface uncovered paths
            val surface = GpuDoubleBufferedSurface(width = 6, height = 6, gpuContext = vkFallback)
            expect(surface.backendType).toEqual(GpuBackendType.VULKAN)
            surface.clearBackBuffer(0, 0, 6, 6, RgbaColor(0, 0, 0, 0))
            surface.clearBackBuffer(1, 1, 4, 4, RgbaColor(10, 20, 30, 255))
            surface.blendPixelOnBackBuffer(2, 2, RgbaColor(200, 100, 50, 255), 1.0f, "source-over")
            surface.blendPixelOnBackBuffer(3, 3, RgbaColor(200, 100, 50, 128), 0.5f, "source-over")
            surface.blendPixelOnBackBuffer(4, 4, RgbaColor(100, 150, 200, 100), 1.0f, "copy")
            expect(surface.presentFrontImageBuffer().width).toEqual(6)
            expect(surface.presentFrontRgbaBytes().size).toEqual(6 * 6 * 4)
            expect(surface.presentFrontBgraBytes().size).toEqual(6 * 6 * 4)
            surface.markBackBufferDirty()
            surface.markDirectFrontPresentCompleted()
            surface.resize(8, 8)
            expect(surface.ensureFrontBgraBuffer().size).toEqual(8 * 8 * 4)
            surface.dispose()

            // SoftwareVulkanComputeContext SPIR-V-only AXPY detection (no GLSL, no label)
            val swVk = SoftwareVulkanComputeContext()
            val sMod = swVk.createShaderModule(GpuShaderStageSource(ShaderType.COMPUTE, spirvBytes = GpuTestComputeSpirv.AXPY_SPIRV))
            val sPipe = swVk.createComputePipeline(
                VKComputePipelineDescriptor(
                    computeShader = sMod,
                    bindings = listOf(
                        VKBindingLayout(0, VKBindingType.STORAGE_BUFFER),
                        VKBindingLayout(1, VKBindingType.STORAGE_BUFFER),
                        VKBindingLayout(2, VKBindingType.STORAGE_BUFFER)
                    ),
                    pushConstantSizeBytes = 8
                )
            )
            val sa = swVk.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST)))
            val sb = swVk.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_DST)))
            val sc = swVk.createBuffer(VKBufferDescriptor(16L, setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_SRC)))
            swVk.writeBuffer(sa, floatArrayOf(2f, 4f, 6f, 8f))
            swVk.writeBuffer(sb, floatArrayOf(1f, 1f, 1f, 1f))
            val sg = swVk.createBindGroup(VKBindGroupDescriptor(listOf(VKBindGroupEntry(0, sa), VKBindGroupEntry(1, sb), VKBindGroupEntry(2, sc))))
            swVk.beginComputePass()
            swVk.bindComputePipeline(sPipe)
            swVk.bindComputeGroup(0, sg)
            swVk.pushComputeConstants(0, GpuTestComputeSpirv.axpyPushConstants(3f, 4))
            swVk.dispatchCompute(1, 1, 1)
            swVk.endComputePass()
            swVk.flushAndWaitCompute()
            expect(swVk.readBufferFloats(sc, 0L, 4).toList()).toEqual(listOf(7f, 13f, 19f, 25f))
            swVk.destroyBindGroup(sg)
            swVk.destroyComputePipeline(sPipe)
            swVk.destroyShaderModule(sMod)
            swVk.destroyBuffer(sa)
            swVk.destroyBuffer(sb)
            swVk.destroyBuffer(sc)
        } finally {
            GpuDevice.resetProviders()
        }
    }

    it("VKContext, GLContext defaults, and GPU metadata/descriptor types cover remaining paths") {
        val mvk = MinimalVKContext()
        expect(mvk.backendType).toEqual(GpuBackendType.VULKAN)
        expect(mvk.acceleration).toEqual(GpuAcceleration.SOFTWARE)
        mvk.beginRenderPass()
        mvk.createSampler()
        mvk.destroyComputePipeline(VKComputePipeline(1L, "lbl"))
        mvk.computeMemoryBarrier()
        mvk.endComputePass()
        mvk.flushAndWaitCompute()
        expect(mvk.waitIdleCount).toEqual(1)
        var vkThrown = 0
        try { mvk.createComputePipeline(VKComputePipelineDescriptor(VKShaderModule(1L, ShaderType.COMPUTE))) } catch (_: IllegalStateException) { vkThrown++ }
        try { mvk.beginComputePass() } catch (_: IllegalStateException) { vkThrown++ }
        try { mvk.bindComputePipeline(VKComputePipeline(1L)) } catch (_: IllegalStateException) { vkThrown++ }
        try { mvk.bindComputeGroup(0, VKBindGroup(1L)) } catch (_: IllegalStateException) { vkThrown++ }
        try { mvk.pushComputeConstants(0, ByteArray(4)) } catch (_: IllegalStateException) { vkThrown++ }
        try { mvk.dispatchCompute(1) } catch (_: IllegalStateException) { vkThrown++ }
        try { mvk.dispatchComputeIndirect(VKBuffer(1L, 16L, setOf(VKBufferUsage.STORAGE))) } catch (_: IllegalStateException) { vkThrown++ }
        try { mvk.copyBuffer(VKBuffer(1L, 4L, setOf(VKBufferUsage.STORAGE)), 0L, VKBuffer(2L, 4L, setOf(VKBufferUsage.STORAGE)), 0L, 4L) } catch (_: IllegalStateException) { vkThrown++ }
        try { mvk.fillBuffer(VKBuffer(1L, 4L, setOf(VKBufferUsage.STORAGE)), 0L, 4L, 0) } catch (_: IllegalStateException) { vkThrown++ }
        try { mvk.readBufferBytes(VKBuffer(1L, 4L, setOf(VKBufferUsage.STORAGE)), 0L, 4) } catch (_: IllegalStateException) { vkThrown++ }
        try { mvk.readBufferFloats(VKBuffer(1L, 4L, setOf(VKBufferUsage.STORAGE)), 0L, 1) } catch (_: IllegalStateException) { vkThrown++ }
        try { mvk.readBufferInts(VKBuffer(1L, 4L, setOf(VKBufferUsage.STORAGE)), 0L, 1) } catch (_: IllegalStateException) { vkThrown++ }
        expect(vkThrown).toEqual(12)

        val mgl = MinimalGLContext()
        expect(mgl.backendType).toEqual(GpuBackendType.OPENGL_ES)
        expect(mgl.acceleration).toEqual(GpuAcceleration.HARDWARE)
        mgl.blendEquation()
        mgl.createShader(GpuShaderStageSource(ShaderType.VERTEX, glsl450Source = "void main(){}"))
        expect(mgl.lastShaderSource).toEqual("void main(){}")
        expect(mgl.getUniformBlockIndex(GLProgram(1), "Ubo")).toEqual(0)
        mgl.uniformBlockBinding(GLProgram(1), 0, 0)
        mgl.bindBufferBase(GLBufferTarget.UNIFORM_BUFFER, 0, null)
        mgl.framebufferTexture2D(GLFramebufferTarget.FRAMEBUFFER, GLFramebufferAttachment.COLOR_ATTACHMENT0, GLTextureTarget.TEXTURE_2D, GLTexture(1))
        expect(mgl.checkFramebufferStatus()).toEqual(GLFramebufferStatus.COMPLETE)
        mgl.readPixels(0, 0, 2, 2)

        // Descriptor & enum coverage
        val infoAll = VKContextInfo(
            backend = VKBackendKind.MOLTENVK,
            apiVersion = VKApiVersion.V1_3,
            deviceName = "Test",
            deviceType = VKDeviceType.INTEGRATED_GPU,
            acceleration = GpuAcceleration.SOFTWARE
        )
        expect(infoAll.isHardwareGraphics).toBe(false)
        expect(infoAll.isHardwareCompute).toBe(false)
        expect(VKContextInfo(VKBackendKind.VULKAN_NATIVE, deviceType = VKDeviceType.VIRTUAL_GPU).gpuDeviceType).toEqual(GpuDeviceType.VIRTUAL_GPU)
        expect(VKContextInfo(VKBackendKind.VULKAN_NATIVE, deviceType = VKDeviceType.OTHER).gpuDeviceType).toEqual(GpuDeviceType.OTHER)
        expect(GpuBackendSupport(GpuBackendType.VULKAN, true, true).hardwareAvailable).toBe(true)
        expect(GpuAccelerationPolicy.entries.size).toEqual(3)
        expect(GLCompileStatus(true, "ok").infoLog).toEqual("ok")
        expect(VKTexture(2L, 8, 8).format).toEqual(VKTextureFormat.RGBA8_UNORM)
        expect(GLVertexAttribLayout(0, 3).normalized).toBe(false)
    }

    it("DesktopGLContextImpl covers ES_3_1/3_2, byteData indices/attribs, mip filters, warp/comp fast paths, and blend/scissor") {
        val gl31 = DesktopGLContextImpl(GLContextAttributes(version = GLContextVersion.ES_3_1))
        expect(gl31.contextInfo.version).toEqual(GLContextVersion.ES_3_1)
        val gl32 = DesktopGLContextImpl(GLContextAttributes(version = GLContextVersion.ES_3_2), initialWidth = 10, initialHeight = 10)
        expect(gl32.contextInfo.version).toEqual(GLContextVersion.ES_3_2)

        // Plain `in` attributes + getAttribLocation + empty-name GLUniformLocation
        val vs = gl32.createShader(
            ShaderType.VERTEX,
            """
            in vec2 aPosition;
            in vec4 aColor;
            in vec2 aExtra;
            void main() { gl_Position = vec4(aPosition, 0.0, 1.0); }
            """.trimIndent()
        )
        val fs = gl32.createShader(
            ShaderType.FRAGMENT,
            """
            uniform sampler2D uTex;
            uniform float uDecay;
            void main() { gl_FragColor = vec4(0.8, 0.4, 0.2, 1.0); }
            """.trimIndent()
        )
        val prog = gl32.createProgram(vs, fs)
        gl32.useProgram(prog)
        expect(gl32.getAttribLocation(prog, "aPosition")).toEqual(0)
        expect(gl32.getAttribLocation(prog, "aColor")).toEqual(1)
        expect(gl32.getAttribLocation(prog, "aUnlisted") >= 0).toBe(true)
        val uDecayLoc = gl32.getUniformLocation(prog, "uDecay")!!
        gl32.uniform1f(GLUniformLocation(uDecayLoc.id, ""), 0.9f)

        // byteData vertex attributes for FLOAT, BYTE, UNSIGNED_BYTE, SHORT, UNSIGNED_SHORT
        val byteAttrBuf = gl32.createBuffer()
        gl32.bindBuffer(GLBufferTarget.ARRAY_BUFFER, byteAttrBuf)
        val f0 = (-0.8f).toRawBits()
        val f1 = 0.8f.toRawBits()
        val f2 = 0.0f.toRawBits()
        fun intBytes(v: Int): List<Byte> = listOf(
            (v and 0xFF).toByte(),
            ((v ushr 8) and 0xFF).toByte(),
            ((v ushr 16) and 0xFF).toByte(),
            ((v ushr 24) and 0xFF).toByte()
        )
        val floatAsBytes = (intBytes(f0) + intBytes(f0) + intBytes(f1) + intBytes(f0) + intBytes(f2) + intBytes(f1)).toByteArray()
        gl32.bufferData(GLBufferTarget.ARRAY_BUFFER, floatAsBytes, GLBufferUsage.STATIC_DRAW)
        gl32.enableVertexAttribArray(0)
        gl32.vertexAttribPointer(GLVertexAttribLayout(0, 2, GLDataType.FLOAT, false, 8, 0))

        // BYTE normalized & unnormalized
        val colBytes = gl32.createBuffer()
        gl32.bindBuffer(GLBufferTarget.ARRAY_BUFFER, colBytes)
        gl32.bufferData(GLBufferTarget.ARRAY_BUFFER, byteArrayOf(127, 0, 0, 127, 0, 127, 0, 127, 0, 0, 127, 127), GLBufferUsage.STATIC_DRAW)
        gl32.enableVertexAttribArray(1)
        gl32.vertexAttribPointer(GLVertexAttribLayout(1, 4, GLDataType.BYTE, true, 4, 0))

        // Texture with mipmaps + MIRRORED_REPEAT + mip filters
        val tex = gl32.createTexture()
        gl32.activeTexture(0)
        gl32.bindTexture(GLTextureTarget.TEXTURE_2D, tex)
        gl32.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 4, 4, ByteArray(4 * 4 * 4) { 200.toByte() })
        gl32.generateMipmap(GLTextureTarget.TEXTURE_2D)

        // Enable BLEND + SCISSOR_TEST to exercise general fragment path & writeFragment blending
        gl32.enable(GLCapability.BLEND)
        gl32.enable(GLCapability.SCISSOR_TEST)
        gl32.scissor(0, 0, 10, 10)
        gl32.blendFunc(GLBlendFactor.SRC_ALPHA, GLBlendFactor.ONE_MINUS_SRC_ALPHA)

        for (mf in listOf(
            GLTextureFilter.NEAREST_MIPMAP_NEAREST,
            GLTextureFilter.LINEAR_MIPMAP_NEAREST,
            GLTextureFilter.NEAREST_MIPMAP_LINEAR,
            GLTextureFilter.LINEAR_MIPMAP_LINEAR
        )) {
            gl32.texParameters(
                GLTextureTarget.TEXTURE_2D,
                GLTextureParameters(minFilter = mf, wrapS = GLTextureWrap.MIRRORED_REPEAT, wrapT = GLTextureWrap.MIRRORED_REPEAT)
            )
            gl32.drawArrays(GLPrimitive.POINTS, 0, 3)
            gl32.drawArrays(GLPrimitive.LINES, 0, 2)
            gl32.drawArrays(GLPrimitive.TRIANGLES, 0, 3)
        }

        // ByteData UNSIGNED_SHORT and UNSIGNED_INT index buffers + >32 indices vertex cache
        val iboShortBytes = gl32.createBuffer()
        gl32.bindBuffer(GLBufferTarget.ELEMENT_ARRAY_BUFFER, iboShortBytes)
        val shortIdxBytes = ByteArray(36 * 2)
        for (k in 0 until 36) {
            val v = k % 3
            shortIdxBytes[k * 2] = v.toByte()
            shortIdxBytes[k * 2 + 1] = 0
        }
        gl32.bufferData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, shortIdxBytes, GLBufferUsage.STATIC_DRAW)
        gl32.drawElements(GLPrimitive.TRIANGLES, 36, GLIndexType.UNSIGNED_SHORT, 0)

        val iboIntBytes = gl32.createBuffer()
        gl32.bindBuffer(GLBufferTarget.ELEMENT_ARRAY_BUFFER, iboIntBytes)
        val intIdxBytes = ByteArray(36 * 4)
        for (k in 0 until 36) {
            intIdxBytes[k * 4] = (k % 3).toByte()
        }
        gl32.bufferData(GLBufferTarget.ELEMENT_ARRAY_BUFFER, intIdxBytes, GLBufferUsage.STATIC_DRAW)
        gl32.drawElements(GLPrimitive.TRIANGLES, 36, GLIndexType.UNSIGNED_INT, 0)

        // Warp quad fast path (both winding orderings, wrapRepeat=true and false)
        gl32.disable(GLCapability.BLEND)
        gl32.disable(GLCapability.SCISSOR_TEST)
        val quadBuf = gl32.createBuffer()
        gl32.bindBuffer(GLBufferTarget.ARRAY_BUFFER, quadBuf)
        gl32.bufferData(
            GLBufferTarget.ARRAY_BUFFER,
            floatArrayOf(
                -1f, -1f, 0f, 0f,
                -1f, 1f, 0f, 1f,
                1f, 1f, 1f, 1f,
                -1f, -1f, 0f, 0f,
                1f, 1f, 1f, 1f,
                1f, -1f, 1f, 0f
            ),
            GLBufferUsage.STATIC_DRAW
        )
        gl32.disableVertexAttribArray(1)
        gl32.vertexAttribPointer(GLVertexAttribLayout(0, 4, GLDataType.FLOAT, false, 16, 0))
        gl32.uniform1f(gl32.getUniformLocation(prog, "uTexWrap")!!, 1f)
        gl32.drawArrays(GLPrimitive.TRIANGLES, 0, 6)
        gl32.uniform1f(gl32.getUniformLocation(prog, "uTexWrap")!!, 0f)
        gl32.texParameters(GLTextureTarget.TEXTURE_2D, GLTextureParameters(wrapS = GLTextureWrap.CLAMP_TO_EDGE))
        gl32.drawArrays(GLPrimitive.TRIANGLES, 0, 6)

        // Comp quad fast path: same-size echoAlpha=0 with doBlend=false & doBlend=true, and echoAlpha>0 with doBlend=true
        val compTex = gl32.createTexture()
        gl32.bindTexture(GLTextureTarget.TEXTURE_2D, compTex)
        gl32.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 10, 10, ByteArray(10 * 10 * 4) { 150.toByte() })
        val prevTex = gl32.createTexture()
        gl32.activeTexture(1)
        gl32.bindTexture(GLTextureTarget.TEXTURE_2D, prevTex)
        gl32.texImage2D(GLTextureTarget.TEXTURE_2D, 0, GLTextureFormat.RGBA8, 10, 10, ByteArray(10 * 10 * 4) { 50 })
        gl32.activeTexture(0)

        val fsComp = gl32.createShader(ShaderType.FRAGMENT, "uniform float uEchoAlpha; uniform float uBrighten; uniform float uInvert; uniform float uGamma; void main() { gl_FragColor = vec4(1.0); }")
        val compProg = gl32.createProgram(vs, fsComp)
        gl32.useProgram(compProg)
        gl32.uniform1f(gl32.getUniformLocation(compProg, "uEchoAlpha")!!, 0f)
        gl32.uniform1f(gl32.getUniformLocation(compProg, "uBlendProgress")!!, 1f)
        gl32.uniform1f(gl32.getUniformLocation(compProg, "uBrighten")!!, 1f)
        gl32.uniform1f(gl32.getUniformLocation(compProg, "uInvert")!!, 1f)
        gl32.uniform1f(gl32.getUniformLocation(compProg, "uGamma")!!, 1.5f)
        gl32.drawArrays(GLPrimitive.TRIANGLE_STRIP, 0, 4)

        gl32.uniform1f(gl32.getUniformLocation(compProg, "uBlendProgress")!!, 0.5f)
        gl32.drawArrays(GLPrimitive.TRIANGLE_STRIP, 0, 4)

        gl32.uniform1f(gl32.getUniformLocation(compProg, "uEchoAlpha")!!, 0.3f)
        gl32.drawArrays(GLPrimitive.TRIANGLE_STRIP, 0, 4)

        // General MilkDrop comp evaluation via BLEND enabled or POINTS
        gl32.enable(GLCapability.BLEND)
        gl32.drawArrays(GLPrimitive.POINTS, 0, 3)

        val px = gl32.readPixels(0, 0, 10, 10, GLReadFormat.RGBA8)
        expect(px.size).toEqual(10 * 10 * 4)

        gl32.deleteBuffer(quadBuf)
        gl32.deleteBuffer(iboIntBytes)
        gl32.deleteBuffer(iboShortBytes)
        gl32.deleteBuffer(colBytes)
        gl32.deleteBuffer(byteAttrBuf)
        gl32.deleteTexture(prevTex)
        gl32.deleteTexture(compTex)
        gl32.deleteTexture(tex)
        gl32.deleteProgram(compProg)
        gl32.deleteProgram(prog)
        gl32.deleteShader(fsComp)
        gl32.deleteShader(fs)
        gl32.deleteShader(vs)
    }

    it("DesktopVKContextImpl covers indexed offsets, warp/comp fast & non-fast paths, triangle blending, and >32 vertex cache") {
        val vk = DesktopVKContextImpl(initialWidth = 8, initialHeight = 8)
        val vs = vk.createShaderModule(GpuShaderStageSource(ShaderType.VERTEX, glsl450Source = "void main(){}"))
        val fsPlain = vk.createShaderModule(GpuShaderStageSource(ShaderType.FRAGMENT, glsl450Source = "void main(){}"))
        val fsWarp = vk.createShaderModule(GpuShaderStageSource(ShaderType.FRAGMENT, glsl450Source = "uniform float uDecay; void main(){}"))
        val fsComp = vk.createShaderModule(GpuShaderStageSource(ShaderType.FRAGMENT, glsl450Source = "uniform float uEchoAlpha; void main(){}"))

        val tex = vk.createTexture(VKTextureDescriptor(8, 8, VKTextureFormat.RGBA8_UNORM), ByteArray(8 * 8 * 4) { 180.toByte() })
        val prevTex = vk.createTexture(VKTextureDescriptor(8, 8, VKTextureFormat.RGBA8_UNORM), ByteArray(8 * 8 * 4) { 40 })
        val ubo = vk.createBuffer(VKBufferDescriptor(48L, setOf(VKBufferUsage.UNIFORM)))
        val samplerClamp = vk.createSampler(VKSamplerDescriptor(VKFilter.NEAREST, VKFilter.NEAREST, VKAddressMode.CLAMP_TO_EDGE, VKAddressMode.CLAMP_TO_EDGE))

        val vbo = vk.createBuffer(VKBufferDescriptor(6 * 4 * 4L, setOf(VKBufferUsage.VERTEX)))
        vk.writeBuffer(
            vbo,
            floatArrayOf(
                -1f, -1f, 0f, 0f,
                1f, -1f, 1f, 0f,
                -1f, 1f, 0f, 1f,
                1f, -1f, 1f, 0f,
                1f, 1f, 1f, 1f,
                -1f, 1f, 0f, 1f
            )
        )
        val iboShort = vk.createBuffer(VKBufferDescriptor(72L, setOf(VKBufferUsage.INDEX)))
        val shortIdx = ByteArray(72)
        for (i in 0 until 36) shortIdx[i * 2] = (i % 6).toByte()
        vk.writeBuffer(iboShort, shortIdx)

        val iboInt = vk.createBuffer(VKBufferDescriptor(144L, setOf(VKBufferUsage.INDEX)))
        val intIdx = ByteArray(144)
        for (i in 0 until 36) intIdx[i * 4] = (i % 6).toByte()
        vk.writeBuffer(iboInt, intIdx)

        val layout4 = VKVertexLayout(16, listOf(VKVertexAttribute(0, 4, 0)))
        val plainPipe = vk.createRenderPipeline(
            VKRenderPipelineDescriptor(vs, fsPlain, layout4, blend = VKBlendState(enabled = true, srcColorFactor = GLBlendFactor.SRC_ALPHA, dstColorFactor = GLBlendFactor.ONE))
        )
        val warpPipe = vk.createRenderPipeline(VKRenderPipelineDescriptor(vs, fsWarp, layout4))
        val warpLinePipe = vk.createRenderPipeline(VKRenderPipelineDescriptor(vs, fsWarp, layout4, topology = VKPrimitiveTopology.LINE_LIST))
        val compPipe = vk.createRenderPipeline(VKRenderPipelineDescriptor(vs, fsComp, layout4, blend = VKBlendState(enabled = true)))
        val compLinePipe = vk.createRenderPipeline(VKRenderPipelineDescriptor(vs, fsComp, layout4, topology = VKPrimitiveTopology.LINE_LIST))

        val bg = vk.createBindGroup(
            VKBindGroupDescriptor(
                listOf(
                    VKBindGroupEntry(0, buffer = ubo),
                    VKBindGroupEntry(1, texture = tex),
                    VKBindGroupEntry(2, sampler = samplerClamp),
                    VKBindGroupEntry(3, texture = prevTex)
                )
            )
        )

        vk.beginRenderPass(VKRenderPassDescriptor(loadOp = VKLoadOp.CLEAR, clearColor = RgbaColor.BLACK))
        vk.setViewport(0f, 0f, 8f, 8f)
        vk.setScissor(0, 0, 8, 8)
        vk.bindVertexBuffer(vbo)

        // Plain additive triangle fast path + >32 indices cache + UNSIGNED_SHORT/UNSIGNED_INT
        vk.bindPipeline(plainPipe)
        vk.bindIndexBuffer(iboShort, GLIndexType.UNSIGNED_SHORT)
        vk.drawIndexed(36)
        vk.bindIndexBuffer(iboInt, GLIndexType.UNSIGNED_INT)
        vk.drawIndexed(36)

        // Warp quad fast path with clamp + warp triangle fast path (3 vertices) + LINE_LIST evaluateFragment
        vk.bindPipeline(warpPipe)
        vk.setBindGroup(0, bg)
        vk.writeBuffer(ubo, floatArrayOf(0.9f))
        vk.draw(6) // warp quad fast path (clamp)
        vk.writeBuffer(ubo, floatArrayOf(0f, 0.85f))
        vk.draw(3) // warp triangle fast path
        vk.bindPipeline(warpLinePipe)
        vk.draw(2) // warp evaluateFragment

        // Comp quad fast path (echoAlpha=0 doBlend=false & true, echoAlpha>0 doBlend=false) + LINE_LIST evaluateFragment
        vk.bindPipeline(compPipe)
        vk.pushConstants(compPipe, floatArrayOf(1.0f, 1.2f, 1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f))
        vk.draw(6)
        vk.pushConstants(compPipe, floatArrayOf(0.5f, 1.2f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 0f))
        vk.draw(6)
        vk.pushConstants(compPipe, floatArrayOf(1.0f, 1.4f, 1.2f, 0.3f, 2f, 1f, 1f, 1f, 1f, 0f, 0f, 0f))
        vk.draw(6)
        vk.bindPipeline(compLinePipe)
        vk.pushConstants(compLinePipe, floatArrayOf(1.0f, 1.4f, 1.2f, 0.3f, 3f, 1f, 1f, 1f, 1f, 0f, 0f, 0f))
        vk.draw(2)

        vk.endRenderPass()
        expect(vk.drawCallCount > 0L).toBe(true)
        expect(vk.readPixels(0, 0, 8, 8).size).toEqual(8 * 8 * 4)

        vk.destroyBindGroup(bg)
        vk.destroyPipeline(compLinePipe)
        vk.destroyPipeline(compPipe)
        vk.destroyPipeline(warpLinePipe)
        vk.destroyPipeline(warpPipe)
        vk.destroyPipeline(plainPipe)
        vk.destroyBuffer(iboInt)
        vk.destroyBuffer(iboShort)
        vk.destroyBuffer(vbo)
        vk.destroySampler(samplerClamp)
        vk.destroyBuffer(ubo)
        vk.destroyTexture(prevTex)
        vk.destroyTexture(tex)
        vk.destroyShaderModule(fsComp)
        vk.destroyShaderModule(fsWarp)
        vk.destroyShaderModule(fsPlain)
        vk.destroyShaderModule(vs)
    }
}
