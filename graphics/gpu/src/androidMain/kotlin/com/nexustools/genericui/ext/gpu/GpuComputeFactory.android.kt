package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.VKBackendKind
import com.nexustools.genericui.component.media.VKContext

actual object GpuComputeFactory {
    actual fun createComputeContext(forceSoftware: Boolean): VKContext =
        SoftwareVulkanComputeContext(
            deviceName = "Android Software Vulkan Compute",
            backend = VKBackendKind.VULKAN_NATIVE
        )

    actual fun compileGlslComputeToSpirv(glslSource: String, entryPoint: String): ByteArray? = null
}
