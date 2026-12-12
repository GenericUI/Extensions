package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.gpu.swing.LwjglVulkanComputeContext
import org.lwjgl.util.shaderc.Shaderc

actual object GpuComputeFactory {
    actual val supportsRuntimeGlslCompilation: Boolean by lazy {
        try {
            val compiler = Shaderc.shaderc_compiler_initialize()
            if (compiler != 0L) {
                Shaderc.shaderc_compiler_release(compiler)
                true
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    actual fun createComputeContext(forceSoftware: Boolean): VKContext {
        if (forceSoftware) {
            return SoftwareVulkanComputeContext()
        }
        return try {
            val hw = LwjglVulkanComputeContext(forceSoftwareDevice = false)
            if (hw.contextInfo.isHardwareCompute) {
                hw
            } else {
                hw.close()
                SoftwareVulkanComputeContext()
            }
        } catch (_: Throwable) {
            SoftwareVulkanComputeContext()
        }
    }

    actual fun compileGlslComputeToSpirv(glslSource: String, entryPoint: String): ByteArray? {
        if (!supportsRuntimeGlslCompilation) {
            throw UnsupportedBackendCapabilityException(
                capability = "runtimeGlslToSpirvCompilation",
                backendName = "JVM LWJGL Shaderc",
                message = "Runtime GLSL-to-SPIR-V compute shader compilation requires LWJGL Shaderc native libraries."
            )
        }
        return try {
            LwjglVulkanComputeContext.compileGlslToSpirv(glslSource, entryPoint)
        } catch (_: Throwable) {
            null
        }
    }
}
