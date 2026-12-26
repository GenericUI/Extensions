package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.style.color.RgbaColor

/**
 * Configuration for simulating Apple Liquid Glass material optics (translucent frosted backdrop,
 * saturation vibrancy, edge refraction, specular highlight rim, and adaptive light/dark tinting)
 * in `:extensions:ui:alien`.
 */
data class LiquidGlassConfig(
    val enabled: Boolean = true,
    val platform: LiquidGlassPlatform = LiquidGlassPlatform.IOS,
    val blurRadiusPx: Int = platform.defaultBlurRadiusPx,
    val tintOpacity: Float = platform.defaultTintOpacity,
    val tintColorLight: RgbaColor = DEFAULT_LIGHT_TINT,
    val tintColorDark: RgbaColor = DEFAULT_DARK_TINT,
    val specularRimOpacity: Float = platform.defaultSpecularRimOpacity,
    val specularRimWidthPx: Float = platform.defaultSpecularRimWidthPx,
    val refractionStrength: Float = platform.defaultRefractionStrength,
    val saturationBoost: Float = platform.defaultSaturationBoost,
    val cornerRadiusPx: Float = platform.defaultCornerRadiusPx,
    val darkMode: Boolean? = null,
    val showDeviceFrame: Boolean = false
) {
    init {
        require(blurRadiusPx >= 0) { "blurRadiusPx must be >= 0, got $blurRadiusPx" }
        require(tintOpacity in 0f..1f) { "tintOpacity must be in 0f..1f, got $tintOpacity" }
        require(specularRimOpacity in 0f..1f) {
            "specularRimOpacity must be in 0f..1f, got $specularRimOpacity"
        }
        require(specularRimWidthPx >= 0f) {
            "specularRimWidthPx must be >= 0f, got $specularRimWidthPx"
        }
        require(refractionStrength in 0f..1f) {
            "refractionStrength must be in 0f..1f, got $refractionStrength"
        }
        require(saturationBoost in 0f..3f) {
            "saturationBoost must be in 0f..3f, got $saturationBoost"
        }
        require(cornerRadiusPx >= 0f) { "cornerRadiusPx must be >= 0f, got $cornerRadiusPx" }
    }

    /**
     * Resolves whether dark glass material should be used given an optional session [ThemeMode].
     * Explicit [darkMode] always takes precedence; otherwise [ThemeMode.DARK] selects dark glass.
     */
    fun resolveEffectiveDarkMode(sessionThemeMode: ThemeMode?): Boolean =
        darkMode ?: (sessionThemeMode == ThemeMode.DARK)

    /**
     * Returns the adaptive glass tint color for light or dark appearance.
     */
    fun resolveGlassTint(isDark: Boolean): RgbaColor =
        if (isDark) tintColorDark else tintColorLight

    companion object {
        val DEFAULT_LIGHT_TINT: RgbaColor = RgbaColor(246, 249, 255, 255)
        val DEFAULT_DARK_TINT: RgbaColor = RgbaColor(22, 26, 36, 255)

        fun forPlatform(
            platform: LiquidGlassPlatform,
            darkMode: Boolean? = null,
            showDeviceFrame: Boolean = false
        ): LiquidGlassConfig = LiquidGlassConfig(
            enabled = true,
            platform = platform,
            darkMode = darkMode,
            showDeviceFrame = showDeviceFrame
        )
    }
}
