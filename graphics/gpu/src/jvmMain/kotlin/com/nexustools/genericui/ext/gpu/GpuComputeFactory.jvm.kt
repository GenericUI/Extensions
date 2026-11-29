package com.nexustools.genericui.ext.gpu

import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.ext.gpu.swing.LwjglVulkanComputeContext

actual object GpuComputeFactory {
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

    actual fun compileGlslComputeToSpirv(glslSource: String, entryPoint: String): ByteArray? = try {
        LwjglVulkanComputeContext.compileGlslToSpirv(glslSource, entryPoint)
    } catch (_: Throwable) {
        null
    }
}
