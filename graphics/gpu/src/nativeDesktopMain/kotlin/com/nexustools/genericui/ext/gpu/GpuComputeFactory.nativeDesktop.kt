package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.ext.gpu.desktop.NativeVulkanComputeContext

actual object GpuComputeFactory {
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
        } catch (_: Throwable) {
            SoftwareVulkanComputeContext()
        }
    }

    actual fun compileGlslComputeToSpirv(glslSource: String, entryPoint: String): ByteArray? = null
}
