package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.nativeimpl.shell.ContextMenuNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl

/**
 * Server-side [SystemTrayNativeImpl] stub when running over remote sessions.
 */
class RemoteSystemTrayNativeImpl : SystemTrayNativeImpl {
    override val isSupported: Boolean = false
    override fun setIcon(iconPathOrUrl: String?) {}
    override fun setTooltip(tooltip: String?) {}
    override fun setBadgeText(badge: String?) {}
    override fun setContextMenu(menuImpl: ContextMenuNativeImpl<*>?) {}
    override fun setOnTrayIconClicked(listener: (() -> Unit)?) {}
    override fun dispose() {}
}
