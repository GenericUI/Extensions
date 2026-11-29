package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdatePropsMessage
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuNativeImpl
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import com.nexustools.genericui.style.theme.ThemeConfig

/**
 * Server-side [ApplicationNativeImpl] used when a server [com.nexustools.genericui.component.shell.Application]
 * or headless fragment host is initialized against a [RemoteNativeFactory].
 */
class RemoteApplicationNativeImpl(
    private val session: RemoteServerSessionBridge? = null
) : ApplicationNativeImpl<String> {

    override val nativeApplication: String
        get() = session?.sessionId ?: "remote-app"

    private var themeMode: ThemeMode = ThemeMode.LIGHT
    private var themeColorHex: String? = null
    private var themeConfig: ThemeConfig = ThemeConfig.DEFAULT
    private var offlineListener: ((Boolean) -> Unit)? = null
    private var disposed: Boolean = false

    override fun setThemeMode(mode: ThemeMode) {
        themeMode = mode
        session?.send(
            RemoteUpdatePropsMessage(
                componentId = "__app__",
                props = listOf(RemotePropEntry.ofString("themeMode", mode.name))
            )
        )
    }

    override fun getThemeMode(): ThemeMode = themeMode

    override fun setThemeColor(colorHex: String?) {
        themeColorHex = colorHex
        session?.send(
            RemoteUpdatePropsMessage(
                componentId = "__app__",
                props = listOf(RemotePropEntry.ofString("themeColorHex", colorHex))
            )
        )
    }

    override fun getThemeColor(): String? = themeColorHex

    override fun setThemeConfig(config: ThemeConfig) {
        themeConfig = config
    }

    override fun getThemeConfig(): ThemeConfig = themeConfig

    override fun addStyleSheet(styleSheet: PrecompiledStyleSheet) {}
    override fun removeStyleSheet(styleSheet: PrecompiledStyleSheet) {}

    override fun isOffline(): Boolean = false

    override fun setOnOfflineChanged(listener: ((Boolean) -> Unit)?) {
        offlineListener = listener
    }

    override fun setMacApplicationMenu(menuImpl: MenuNativeImpl<*>?, appTitle: String?) {
        val menuId = (menuImpl as? RemoteBaseNativeImpl)?.componentId
        session?.send(
            RemoteUpdatePropsMessage(
                componentId = "__app__",
                props = listOf(
                    RemotePropEntry.ofString("macAppMenuId", menuId),
                    RemotePropEntry.ofString("macAppTitle", appTitle)
                )
            )
        )
    }

    override fun runEventLoop(onStarted: () -> Unit) {
        onStarted()
    }

    override fun exitApplication(exitCode: Int) {
        dispose()
    }

    override fun dispose() {
        disposed = true
        offlineListener = null
    }
}
