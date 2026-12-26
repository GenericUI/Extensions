package com.nexustools.genericui.ext.fontawesome

import com.nexustools.genericui.enums.system.BackendTarget

/**
 * Declares which native icon rendering capabilities a backend supports for strict 3-tier selection.
 */
data class FontAwesomeBackendCapabilities(
    val supportsSvg: Boolean,
    val supportsAndroidVectorXml: Boolean,
    val supportsMultiFont: Boolean,
    val supportsRasterDrawable: Boolean = true
) {
    companion object {
        /**
         * Derives default rendering capabilities for the specified GenericUI [target].
         */
        fun forTarget(target: BackendTarget): FontAwesomeBackendCapabilities = when (target) {
            BackendTarget.Web -> FontAwesomeBackendCapabilities(
                supportsSvg = true,
                supportsAndroidVectorXml = false,
                supportsMultiFont = true,
                supportsRasterDrawable = true
            )
            BackendTarget.Android -> FontAwesomeBackendCapabilities(
                supportsSvg = false,
                supportsAndroidVectorXml = true,
                supportsMultiFont = true,
                supportsRasterDrawable = true
            )
            BackendTarget.Windows,
            BackendTarget.MacOS,
            BackendTarget.Gtk,
            BackendTarget.Kde,
            BackendTarget.IOS,
            BackendTarget.IPadOS -> FontAwesomeBackendCapabilities(
                supportsSvg = true,
                supportsAndroidVectorXml = false,
                supportsMultiFont = true,
                supportsRasterDrawable = true
            )
            BackendTarget.Swing -> FontAwesomeBackendCapabilities(
                supportsSvg = false,
                supportsAndroidVectorXml = false,
                supportsMultiFont = true,
                supportsRasterDrawable = true
            )
            BackendTarget.Curses -> FontAwesomeBackendCapabilities(
                supportsSvg = false,
                supportsAndroidVectorXml = false,
                supportsMultiFont = false,
                supportsRasterDrawable = true
            )
        }
    }
}
