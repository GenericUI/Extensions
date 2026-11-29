package com.nexustools.genericui.ext.webviewdevtools

/**
 * Document cookie row displayed and edited inside the Application Cookies table.
 */
data class DevToolsCookieEntry(
    val name: String,
    val value: String,
    val domain: String = "",
    val path: String = "/"
)
