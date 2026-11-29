package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.core.GenericUiExtensionRegistry

/**
 * Runtime configuration for the dedicated out-of-process GPU service (`:extensions:graphics:gpuprocess`).
 */
data class GpuProcessConfig(
    val preferHardwareVulkan: Boolean = true,
    val allowAngleFallback: Boolean = true,
    val allowSoftwareFallback: Boolean = true,
    val swingSubprocessMode: Boolean = true,
    val maxCrashRestarts: Int = 3,
    val crashWindowMs: Long = 30_000L,
    val watchdogTimeoutMs: Long = 5_000L,
    val enableGpuTelemetry: Boolean = true,
    val desktopBinaryBaseName: String = "",
    val swingMainClass: String = ""
) {
    /**
     * Resolves the effective desktop GPU binary base name, checking [desktopBinaryBaseName] then
     * [GenericUiExtensionRegistry] (`gpuprocess.desktop.binaryBaseName`).
     */
    fun resolveDesktopBinaryBaseName(): String {
        val explicit = desktopBinaryBaseName.trim()
        if (explicit.isNotEmpty()) return explicit
        val reg = GenericUiExtensionRegistry.getExtensionProperty(KEY_DESKTOP_BINARY_BASE_NAME)
            ?.toString()?.trim().orEmpty()
        return reg.ifEmpty { DEFAULT_DESKTOP_BINARY_BASE_NAME }
    }

    /**
     * Resolves the Swing JVM main class, checking [swingMainClass] then [GenericUiExtensionRegistry]
     * (`gpuprocess.swing.mainClass`).
     */
    fun resolveSwingMainClass(): String {
        val explicit = swingMainClass.trim()
        if (explicit.isNotEmpty()) return explicit
        val reg = GenericUiExtensionRegistry.getExtensionProperty(KEY_SWING_MAIN_CLASS)
            ?.toString()?.trim().orEmpty()
        return reg.ifEmpty { DEFAULT_SWING_MAIN_CLASS }
    }

    companion object {
        const val KEY_DESKTOP_BINARY_BASE_NAME: String = "gpuprocess.desktop.binaryBaseName"
        const val KEY_SWING_MAIN_CLASS: String = "gpuprocess.swing.mainClass"
        const val DEFAULT_DESKTOP_BINARY_BASE_NAME: String = "app-gpu"
        const val DEFAULT_SWING_MAIN_CLASS: String = "com.nexustools.genericui.ext.gpuprocess.GpuProcessMain"
    }
}
