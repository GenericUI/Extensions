package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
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
internal class RemoteApplicationNativeImpl(
    private val session: RemoteServerSessionBridge? = null
) : ApplicationNativeImpl<String> {

    companion object {
        const val APP_COMPONENT_ID: String = "__app__"
    }

    override val nativeApplication: String
        get() = session?.sessionId ?: "remote-app"

    private var themeMode: ThemeMode = ThemeMode.LIGHT
    private var themeColorHex: String? = null
    private var themeConfig: ThemeConfig = ThemeConfig.DEFAULT
    private val attachedStyleSheets = linkedMapOf<String, PrecompiledStyleSheet>()
    private var offlineState: Boolean = false
    private var offlineListener: ((Boolean) -> Unit)? = null
    private var disposed: Boolean = false

    init {
        session?.registerEventListener(APP_COMPONENT_ID) { event ->
            handleAppTelemetryEvent(event)
        }
    }

    override fun setThemeMode(mode: ThemeMode) {
        themeMode = mode
        session?.send(
            RemoteUpdatePropsMessage(
                componentId = APP_COMPONENT_ID,
                props = listOf(RemotePropEntry.ofString("themeMode", mode.name))
            )
        )
    }

    override fun getThemeMode(): ThemeMode = themeMode

    override fun setThemeColor(colorHex: String?) {
        themeColorHex = colorHex
        session?.send(
            RemoteUpdatePropsMessage(
                componentId = APP_COMPONENT_ID,
                props = listOf(RemotePropEntry.ofString("themeColorHex", colorHex))
            )
        )
    }

    override fun getThemeColor(): String? = themeColorHex

    override fun setThemeConfig(config: ThemeConfig) {
        themeConfig = config
    }

    override fun getThemeConfig(): ThemeConfig = themeConfig

    override fun addStyleSheet(styleSheet: PrecompiledStyleSheet) {
        if (disposed) return
        val key = styleSheetKey(styleSheet)
        attachedStyleSheets[key] = styleSheet
        session?.send(
            RemoteUpdatePropsMessage(
                componentId = APP_COMPONENT_ID,
                props = listOf(
                    RemotePropEntry.ofString("addStyleSheetName", styleSheet.name),
                    RemotePropEntry.ofString("addStyleSheetPath", key),
                    RemotePropEntry.ofString("addStyleSheetCss", styleSheet.rawCss)
                )
            )
        )
    }

    override fun removeStyleSheet(styleSheet: PrecompiledStyleSheet) {
        if (disposed) return
        val key = styleSheetKey(styleSheet)
        attachedStyleSheets.remove(key)
        session?.send(
            RemoteUpdatePropsMessage(
                componentId = APP_COMPONENT_ID,
                props = listOf(
                    RemotePropEntry.ofString("removeStyleSheetName", styleSheet.name),
                    RemotePropEntry.ofString("removeStyleSheetPath", key)
                )
            )
        )
    }

    fun activeStyleSheets(): List<PrecompiledStyleSheet> = attachedStyleSheets.values.toList()

    override fun isOffline(): Boolean = offlineState

    fun updateOfflineState(offline: Boolean) {
        if (disposed) return
        if (offlineState != offline) {
            offlineState = offline
            offlineListener?.invoke(offline)
        }
    }

    override fun setOnOfflineChanged(listener: ((Boolean) -> Unit)?) {
        offlineListener = listener
    }

    override fun setSystemApplicationMenu(menuImpl: MenuNativeImpl<*>?, appTitle: String?) {
        val menuId = (menuImpl as? RemoteBaseNativeImpl)?.componentId
        session?.send(
            RemoteUpdatePropsMessage(
                componentId = APP_COMPONENT_ID,
                props = listOf(
                    RemotePropEntry.ofString("systemAppMenuId", menuId),
                    RemotePropEntry.ofString("systemAppTitle", appTitle)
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
        if (disposed) return
        disposed = true
        session?.unregisterEventListener(APP_COMPONENT_ID)
        attachedStyleSheets.clear()
        offlineListener = null
    }

    private fun handleAppTelemetryEvent(event: RemoteEventMessage) {
        if (disposed) return
        when (event.eventKind) {
            RemoteEventKind.EXTENSION_EVENT,
            RemoteEventKind.VALUE_CHANGED -> {
                val tag = event.stringValue?.lowercase()
                if (tag == "connectivity" || tag == "offline" || tag == "network_offline") {
                    updateOfflineState(event.boolValue)
                } else if (tag == "online") {
                    updateOfflineState(!event.boolValue)
                }
            }
            else -> Unit
        }
    }

    private fun styleSheetKey(styleSheet: PrecompiledStyleSheet): String =
        styleSheet.sourcePath.ifBlank { styleSheet.name }
}
