package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.VKContext

/**
 * Platform factory for acquiring a real hardware Vulkan compute [VKContext] (or software fallback)
 * and compiling GLSL compute shaders into SPIR-V bytecode when supported.
 */
expect object GpuComputeFactory {
    val supportsRuntimeGlslCompilation: Boolean
    fun createComputeContext(forceSoftware: Boolean = false): VKContext
    fun compileGlslComputeToSpirv(glslSource: String, entryPoint: String = "main"): ByteArray?
}
