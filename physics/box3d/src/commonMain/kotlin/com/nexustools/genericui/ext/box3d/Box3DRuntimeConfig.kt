package com.nexustools.genericui.ext.box3d

import com.nexustools.genericui.core.GenericUiExtensionRegistry

/**
 * Runtime configuration resolver for `:extensions:physics:box3d` reading extension properties
 * registered in [GenericUiExtensionRegistry] (emitted by `Box3dExtensionContributor`).
 */
object Box3DRuntimeConfig {
    const val PROPERTY_ENABLE_VULKAN: String = "box3d.enableVulkan"
    const val PROPERTY_PREFER_GPU_PROCESS: String = "box3d.preferGpuProcess"

    fun defaultEnableVulkan(): Boolean =
        parseBooleanProperty(GenericUiExtensionRegistry.getExtensionProperty(PROPERTY_ENABLE_VULKAN), defaultValue = true)

    fun defaultPreferGpuProcess(): Boolean =
        parseBooleanProperty(GenericUiExtensionRegistry.getExtensionProperty(PROPERTY_PREFER_GPU_PROCESS), defaultValue = false)

    private fun parseBooleanProperty(raw: Any?, defaultValue: Boolean): Boolean = when (raw) {
        is Boolean -> raw
        is String -> raw.trim().lowercase().let {
            when (it) {
                "true" -> true
                "false" -> false
                else -> defaultValue
            }
        }
        else -> defaultValue
    }
}
