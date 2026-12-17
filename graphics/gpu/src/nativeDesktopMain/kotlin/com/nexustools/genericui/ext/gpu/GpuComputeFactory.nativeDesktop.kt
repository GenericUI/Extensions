package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.gpu.desktop.NativeVulkanComputeContext
import kotlinx.coroutines.CancellationException

actual object GpuComputeFactory {
    actual val supportsRuntimeGlslCompilation: Boolean = false

    actual fun createComputeContext(forceSoftware: Boolean): VKContext {
        if (forceSoftware) {
            return SoftwareVulkanComputeContext()
        }
        return try {
            val hw = NativeVulkanComputeContext(forceSoftwareDevice = false)
            if (hw.contextInfo.isHardwareCompute) {
                hw
            } else {
                hw.destroy()
                SoftwareVulkanComputeContext()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (_: Exception) {
            SoftwareVulkanComputeContext()
        }
    }

    actual fun compileGlslComputeToSpirv(glslSource: String, entryPoint: String): ByteArray? =
        throw UnsupportedBackendCapabilityException(
            capability = "runtimeGlslToSpirvCompilation",
            backendName = "Native Desktop Vulkan Compute",
            message = "Runtime GLSL-to-SPIR-V compute shader compilation is not supported on native desktop without shaderc; supply precompiled SPIR-V bytecode."
        )
}
