package com.nexustools.genericui.ext.fontawesome

/**
 * FontAwesome icon style families covering both Free and licensed Pro packs.
 */
enum class FontAwesomeIconStyle(
    val cssPrefix: String,
    val fontFamily: String,
    val fontWeight: Int,
    val isPro: Boolean
) {
    SOLID(
        cssPrefix = "fa-solid",
        fontFamily = "Font Awesome 6 Free",
        fontWeight = 900,
        isPro = false
    ),
    REGULAR(
        cssPrefix = "fa-regular",
        fontFamily = "Font Awesome 6 Free",
        fontWeight = 400,
        isPro = false
    ),
    BRANDS(
        cssPrefix = "fa-brands",
        fontFamily = "Font Awesome 6 Brands",
        fontWeight = 400,
        isPro = false
    ),
    LIGHT(
        cssPrefix = "fa-light",
        fontFamily = "Font Awesome 6 Pro",
        fontWeight = 300,
        isPro = true
    ),
    THIN(
        cssPrefix = "fa-thin",
        fontFamily = "Font Awesome 6 Pro",
        fontWeight = 100,
        isPro = true
    ),
    DUOTONE(
        cssPrefix = "fa-duotone",
        fontFamily = "Font Awesome 6 Duotone",
        fontWeight = 900,
        isPro = true
    ),
    SHARP_SOLID(
        cssPrefix = "fa-sharp fa-solid",
        fontFamily = "Font Awesome 6 Sharp",
        fontWeight = 900,
        isPro = true
    );

    /**
     * Resolves the CSS class token for the given icon [name] (e.g. `"fa-solid fa-house"`).
     */
    fun cssClassesFor(name: String): String {
        val normalized = name.trim().lowercase().removePrefix("fa-")
        return "$cssPrefix fa-$normalized"
    }
}
