package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.exception.SystemTrayUnsupportedException
import com.nexustools.genericui.nativeimpl.shell.ContextMenuNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl

/**
 * Server-side [SystemTrayNativeImpl] reporting unsupported system tray over remote sessions.
 */
internal class RemoteSystemTrayNativeImpl(
    private val backendName: String = "Remote"
) : SystemTrayNativeImpl {
    override val isSupported: Boolean = false
    override fun setIcon(iconPathOrUrl: String?) = throw SystemTrayUnsupportedException(backendName)
    override fun setMacosIcon(iconPathOrUrl: String?) = throw SystemTrayUnsupportedException(backendName)
    override fun setTooltip(tooltip: String?) = throw SystemTrayUnsupportedException(backendName)
    override fun setBadgeText(badge: String?) = throw SystemTrayUnsupportedException(backendName)
    override fun setContextMenu(menuImpl: ContextMenuNativeImpl<*>?) = throw SystemTrayUnsupportedException(backendName)
    override fun setOnTrayIconClicked(listener: (() -> Unit)?) = throw SystemTrayUnsupportedException(backendName)
    override fun dispose() {}
}
