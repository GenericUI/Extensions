package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.VKBackendKind
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

actual object GpuComputeFactory {
    actual val supportsRuntimeGlslCompilation: Boolean = false

    actual fun createComputeContext(forceSoftware: Boolean): VKContext =
        SoftwareVulkanComputeContext(
            deviceName = "Android Software Vulkan Compute",
            backend = VKBackendKind.VULKAN_NATIVE
        )

    actual fun compileGlslComputeToSpirv(glslSource: String, entryPoint: String): ByteArray? =
        throw UnsupportedBackendCapabilityException(
            capability = "runtimeGlslToSpirvCompilation",
            backendName = "Android Vulkan Compute",
            message = "Runtime GLSL-to-SPIR-V compute shader compilation is not supported on Android without shaderc; supply precompiled SPIR-V bytecode."
        )
}
