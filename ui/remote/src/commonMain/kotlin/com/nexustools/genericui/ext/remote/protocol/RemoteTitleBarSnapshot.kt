package com.nexustools.genericui.ext.remote.protocol

import com.nexustools.genericui.enums.window.TitleBarControlsPlacement

/**
 * Serializable representation of a [com.nexustools.genericui.window.TitleBar] instruction object.
 */
data class RemoteTitleBarSnapshot(
    val embedMenuBar: Boolean = false,
    val showWindowTitle: Boolean = true,
    val showWindowIcon: Boolean = true,
    val heightPx: Int? = null,
    val controlsPlacement: TitleBarControlsPlacement = TitleBarControlsPlacement.PLATFORM_DEFAULT,
    val customTitleBar: Boolean = true,
    val showMinimizeButton: Boolean = true,
    val showMaximizeButton: Boolean = true,
    val showCloseButton: Boolean = true,
    val iconPath: String? = null,
    val leadingComponentIds: List<String> = emptyList(),
    val centerComponentIds: List<String> = emptyList(),
    val trailingComponentIds: List<String> = emptyList()
)
