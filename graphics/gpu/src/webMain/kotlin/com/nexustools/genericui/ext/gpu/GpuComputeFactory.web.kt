package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.VKBackendKind
import com.nexustools.genericui.component.media.VKContext

actual object GpuComputeFactory {
    actual fun createComputeContext(forceSoftware: Boolean): VKContext =
        SoftwareVulkanComputeContext(
            deviceName = "WebGPU Software Compute",
            backend = VKBackendKind.WEBGPU
        )

    actual fun compileGlslComputeToSpirv(glslSource: String, entryPoint: String): ByteArray? = null
}
