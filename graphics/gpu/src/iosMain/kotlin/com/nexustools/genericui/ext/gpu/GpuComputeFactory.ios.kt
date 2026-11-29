package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.VKBackendKind
import com.nexustools.genericui.component.media.VKContext

actual object GpuComputeFactory {
    actual fun createComputeContext(forceSoftware: Boolean): VKContext =
        SoftwareVulkanComputeContext(
            deviceName = "iOS Software MoltenVK Compute",
            backend = VKBackendKind.MOLTENVK
        )

    actual fun compileGlslComputeToSpirv(glslSource: String, entryPoint: String): ByteArray? = null
}
