package com.nexustools.genericui.ext.remote.protocol

import com.nexustools.genericui.enums.window.DisplayCutoutMode

/**
 * Synchronizes window chrome (`title`, `windowIcon`, `TitleBar`, `MenuBar`, `Navbar`,
 * `BottomNavigationBar`, `fullscreen`, `undecorated`) from the remote server to the client.
 */
data class RemoteWindowChromeMessage(
    val windowId: String,
    val title: String,
    val windowIcon: String? = null,
    val fullscreen: Boolean = false,
    val cutoutMode: DisplayCutoutMode = DisplayCutoutMode.DEFAULT,
    val undecorated: Boolean = false,
    val alwaysOnTop: Boolean = false,
    val titleBar: RemoteTitleBarSnapshot? = null,
    val menuBarComponentId: String? = null,
    val navBarComponentId: String? = null,
    val bottomNavigationBarComponentId: String? = null
) : RemoteMessage {
    override val messageType: RemoteMessageType
        get() = RemoteMessageType.WINDOW_CHROME
}
