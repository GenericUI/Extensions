package com.nexustools.genericui.ext.box2d

import com.nexustools.genericui.core.GenericUiExtensionRegistry

/**
 * Runtime configuration resolver for `:extensions:physics:box2d` reading extension properties
 * registered in [GenericUiExtensionRegistry] (emitted by `Box2dExtensionContributor`).
 */
object Box2DRuntimeConfig {
    const val PROPERTY_ENABLE_VULKAN: String = "box2d.enableVulkan"
    const val PROPERTY_PREFER_GPU_PROCESS: String = "box2d.preferGpuProcess"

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
