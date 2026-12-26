package com.nexustools.genericui.ext.alien

/**
 * Target Apple Liquid Glass platform profile used by [LiquidGlassConfig] and [LiquidGlassRenderer]
 * to simulate translucent frosted glass rendering inside `:extensions:ui:alien`.
 */
enum class LiquidGlassPlatform(
    val displayName: String,
    val defaultBlurRadiusPx: Int,
    val defaultTintOpacity: Float,
    val defaultSpecularRimOpacity: Float,
    val defaultSpecularRimWidthPx: Float,
    val defaultRefractionStrength: Float,
    val defaultSaturationBoost: Float,
    val defaultCornerRadiusPx: Float
) {
    IOS(
        displayName = "iOS",
        defaultBlurRadiusPx = 12,
        defaultTintOpacity = 0.24f,
        defaultSpecularRimOpacity = 0.62f,
        defaultSpecularRimWidthPx = 1.5f,
        defaultRefractionStrength = 0.28f,
        defaultSaturationBoost = 1.35f,
        defaultCornerRadiusPx = 28f
    ),
    IPADOS(
        displayName = "iPadOS",
        defaultBlurRadiusPx = 14,
        defaultTintOpacity = 0.20f,
        defaultSpecularRimOpacity = 0.56f,
        defaultSpecularRimWidthPx = 1.5f,
        defaultRefractionStrength = 0.24f,
        defaultSaturationBoost = 1.30f,
        defaultCornerRadiusPx = 20f
    ),
    MACOS(
        displayName = "macOS",
        defaultBlurRadiusPx = 16,
        defaultTintOpacity = 0.18f,
        defaultSpecularRimOpacity = 0.48f,
        defaultSpecularRimWidthPx = 1.0f,
        defaultRefractionStrength = 0.18f,
        defaultSaturationBoost = 1.25f,
        defaultCornerRadiusPx = 12f
    )
}
