@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.gpu.desktop

import kotlinx.cinterop.COpaquePointer

/**
 * OS-specific loader resolving Vulkan C symbols from the host Vulkan loader or MoltenVK.
 */
expect object DesktopVulkanNativeApi {
    fun isAvailable(): Boolean
    fun resolveSymbol(name: String): COpaquePointer?
}
