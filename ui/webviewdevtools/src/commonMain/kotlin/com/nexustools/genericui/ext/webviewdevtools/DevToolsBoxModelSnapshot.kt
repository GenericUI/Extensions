package com.nexustools.genericui.ext.webviewdevtools

/**
 * Box model geometry snapshot returned by `DOM.getBoxModel`.
 */
data class DevToolsBoxModelSnapshot(
    val width: Int = 0,
    val height: Int = 0,
    val marginTop: Double = 0.0,
    val marginRight: Double = 0.0,
    val marginBottom: Double = 0.0,
    val marginLeft: Double = 0.0,
    val borderTop: Double = 0.0,
    val borderRight: Double = 0.0,
    val borderBottom: Double = 0.0,
    val borderLeft: Double = 0.0,
    val paddingTop: Double = 0.0,
    val paddingRight: Double = 0.0,
    val paddingBottom: Double = 0.0,
    val paddingLeft: Double = 0.0,
    val contentWidth: Double = 0.0,
    val contentHeight: Double = 0.0
)
