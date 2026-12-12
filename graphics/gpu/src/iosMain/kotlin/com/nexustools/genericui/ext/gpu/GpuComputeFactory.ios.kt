package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.VKBackendKind
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

actual object GpuComputeFactory {
    actual val supportsRuntimeGlslCompilation: Boolean = false

    actual fun createComputeContext(forceSoftware: Boolean): VKContext =
        SoftwareVulkanComputeContext(
            deviceName = "iOS Software MoltenVK Compute",
            backend = VKBackendKind.MOLTENVK
        )

    actual fun compileGlslComputeToSpirv(glslSource: String, entryPoint: String): ByteArray? =
        throw UnsupportedBackendCapabilityException(
            capability = "runtimeGlslToSpirvCompilation",
            backendName = "iOS MoltenVK Compute",
            message = "Runtime GLSL-to-SPIR-V compute shader compilation is not supported on iOS without shaderc; supply precompiled SPIR-V bytecode."
        )
}
