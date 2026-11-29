package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.VKComputeCapabilities
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat

/**
 * Cross-platform headless/offscreen GPU rendering and compute context over [GpuTexture]s and [GpuBuffer]s.
 *
 * Used by `:extensions:graphics:imageprocessing` for offscreen GPU image filtering & compositing,
 * `:extensions:media` for VLC video frame color-conversion & HDR tone-mapping shaders,
 * and `:extensions:graphics:canvas3d` for offscreen and swapchain GPU resource management.
 */
interface GpuOffscreenContext {
    val backendType: GpuBackendType
    val deviceName: String
    val apiVersion: String
    val vkContext: VKContext?
    val glContext: GLContext?

    val graphicsExecutionMode: GpuExecutionMode
        get() = vkContext?.contextInfo?.graphicsExecutionMode
            ?: if (glContext != null) GpuExecutionMode.HARDWARE else GpuExecutionMode.SOFTWARE

    val computeExecutionMode: GpuExecutionMode
        get() = vkContext?.contextInfo?.computeExecutionMode ?: GpuExecutionMode.UNAVAILABLE

    val isHardwareGraphics: Boolean
        get() = graphicsExecutionMode == GpuExecutionMode.HARDWARE

    val isHardwareCompute: Boolean
        get() = computeExecutionMode == GpuExecutionMode.HARDWARE

    val computeCapabilities: VKComputeCapabilities
        get() = vkContext?.contextInfo?.computeCapabilities ?: VKComputeCapabilities()

    fun uploadTexture(imageBuffer: ImageBuffer): GpuTexture

    fun updateTexture(texture: GpuTexture, imageBuffer: ImageBuffer)

    fun createEmptyTexture(
        width: Int,
        height: Int,
        pixelFormat: PixelFormat = PixelFormat.RGBA_8888
    ): GpuTexture

    fun downloadTexture(texture: GpuTexture): ImageBuffer

    fun destroyTexture(texture: GpuTexture)

    fun createBuffer(sizeBytes: Long, usage: GpuBufferUsage): GpuBuffer

    fun uploadBufferFloats(buffer: GpuBuffer, data: FloatArray)

    fun destroyBuffer(buffer: GpuBuffer)

    fun compileComputeOrFragmentKernel(
        vulkanGlsl450: String,
        gles300Shader: String
    ): GpuShaderProgram

    fun destroyShaderProgram(program: GpuShaderProgram)

    fun dispatchImageKernel(
        program: GpuShaderProgram,
        inputs: List<GpuTexture>,
        output: GpuTexture,
        uniforms: FloatArray
    )

    fun createComputeProgram(
        spirvBytes: ByteArray,
        entryPoint: String = "main",
        label: String? = null
    ): GpuShaderProgram {
        throw IllegalStateException("Compute programs are not supported on $backendType ($deviceName)")
    }

    fun createComputeProgramFromGlsl(
        glslSource: String,
        label: String? = null
    ): GpuShaderProgram {
        throw IllegalStateException("GLSL compute compilation is not supported on $backendType ($deviceName)")
    }

    fun dispatchCompute(
        program: GpuShaderProgram,
        storageBuffers: Map<Int, GpuBuffer>,
        pushConstants: ByteArray? = null,
        groupX: Int,
        groupY: Int = 1,
        groupZ: Int = 1
    ) {
        throw IllegalStateException("Compute dispatch is not supported on $backendType ($deviceName)")
    }

    fun downloadBufferBytes(buffer: GpuBuffer, offset: Long = 0L, byteLength: Int): ByteArray {
        throw IllegalStateException("Buffer byte readback is not supported on $backendType ($deviceName)")
    }

    fun downloadBufferFloats(buffer: GpuBuffer, offset: Long = 0L, floatCount: Int): FloatArray {
        val bytes = downloadBufferBytes(buffer, offset, floatCount * 4)
        return FloatArray(floatCount) { i ->
            val o = i * 4
            val bits = (bytes[o].toInt() and 0xFF) or
                ((bytes[o + 1].toInt() and 0xFF) shl 8) or
                ((bytes[o + 2].toInt() and 0xFF) shl 16) or
                ((bytes[o + 3].toInt() and 0xFF) shl 24)
            Float.fromBits(bits)
        }
    }
}
