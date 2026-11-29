package com.nexustools.genericui.ext.remote.spi

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.ext.remote.protocol.RemoteBinaryCodecHelpers
import com.nexustools.genericui.window.IWindow
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer

/**
 * Complete snapshot of the remote client's backend, viewport metrics, registered extension
 * capabilities, and all 26 fields of [TitleCapabilities] so the remote server can adapt
 * titlebar, menubar, and navbar chrome natively to the client's platform.
 */
data class RemoteClientCapabilitiesSnapshot(
    val backendTarget: BackendTarget = BackendTarget.Swing,
    val viewportWidth: Int = 1280,
    val viewportHeight: Int = 800,
    val displayDensityScale: Float = 1f,
    val supportsSystemMenuBar: Boolean = false,
    val supportsMultipleWindows: Boolean = true,
    val titleCapabilities: TitleCapabilities = TitleCapabilities(),
    val supportedExtensions: Set<String> = emptySet()
) {
    fun writeTo(writer: WritableByteBuffer) {
        RemoteBinaryCodecHelpers.writeUtf8(writer, backendTarget.id)
        writer.writeInt(viewportWidth)
        writer.writeInt(viewportHeight)
        writer.writeFloat(displayDensityScale)
        writer.writeBoolean(supportsSystemMenuBar)
        writer.writeBoolean(supportsMultipleWindows)

        val tc = titleCapabilities
        writer.writeBoolean(tc.isSupported)
        writer.writeBoolean(tc.isEmulated)
        writer.writeBoolean(tc.supportsCustomTitleBar)
        writer.writeBoolean(tc.supportsCustomComponents)
        writer.writeBoolean(tc.supportsLeadingComponents)
        writer.writeBoolean(tc.supportsCenterComponents)
        writer.writeBoolean(tc.supportsTrailingComponents)
        writer.writeBoolean(tc.supportsEmbeddedMenuBar)
        writer.writeBoolean(tc.supportsNavbarMenuBar)
        writer.writeBoolean(tc.supportsWindowIcon)
        writer.writeBoolean(tc.supportsWindowTitle)
        writer.writeBoolean(tc.supportsMinimizeButton)
        writer.writeBoolean(tc.supportsMaximizeButton)
        writer.writeBoolean(tc.supportsCloseButton)
        writer.writeBoolean(tc.supportsCollapseToggle)
        writer.writeBoolean(tc.supportsControlsPlacement)
        writer.writeBoolean(tc.supportsCustomHeight)
        writer.writeBoolean(tc.supportsSystemAeroOrBackdrop)
        writer.writeBoolean(tc.isToolWindowTitleBar)
        writer.writeBoolean(tc.isTitleBarRequired)
        writer.writeBoolean(tc.titleBarRendersAsNavbar)
        writer.writeBoolean(tc.menuBarRendersAsNavbar)
        writer.writeBoolean(tc.menuBarMergesIntoTitleNavbar)
        RemoteBinaryCodecHelpers.writeUtf8(writer, tc.defaultControlsPlacement.name)
        writer.writeBoolean(tc.prefersBlurredTranslucentOverlayTitleBar)
        writer.writeBoolean(tc.usesNativeOverlayTitleBarControls)

        RemoteBinaryCodecHelpers.writeStringList(writer, supportedExtensions.toList())
    }

    companion object {
        fun readFrom(reader: ReadableByteBuffer): RemoteClientCapabilitiesSnapshot {
            val targetId = RemoteBinaryCodecHelpers.readUtf8(reader)
            val backend = BackendTarget.fromId(targetId) ?: BackendTarget.Swing
            val vpW = reader.nextInt()
            val vpH = reader.nextInt()
            val density = reader.nextFloat()
            val sysMenuBar = reader.nextBoolean()
            val multiWin = reader.nextBoolean()

            val isSupported = reader.nextBoolean()
            val isEmulated = reader.nextBoolean()
            val supportsCustomTitleBar = reader.nextBoolean()
            val supportsCustomComponents = reader.nextBoolean()
            val supportsLeadingComponents = reader.nextBoolean()
            val supportsCenterComponents = reader.nextBoolean()
            val supportsTrailingComponents = reader.nextBoolean()
            val supportsEmbeddedMenuBar = reader.nextBoolean()
            val supportsNavbarMenuBar = reader.nextBoolean()
            val supportsWindowIcon = reader.nextBoolean()
            val supportsWindowTitle = reader.nextBoolean()
            val supportsMinimizeButton = reader.nextBoolean()
            val supportsMaximizeButton = reader.nextBoolean()
            val supportsCloseButton = reader.nextBoolean()
            val supportsCollapseToggle = reader.nextBoolean()
            val supportsControlsPlacement = reader.nextBoolean()
            val supportsCustomHeight = reader.nextBoolean()
            val supportsSystemAeroOrBackdrop = reader.nextBoolean()
            val isToolWindowTitleBar = reader.nextBoolean()
            val isTitleBarRequired = reader.nextBoolean()
            val titleBarRendersAsNavbar = reader.nextBoolean()
            val menuBarRendersAsNavbar = reader.nextBoolean()
            val menuBarMergesIntoTitleNavbar = reader.nextBoolean()
            val placementName = RemoteBinaryCodecHelpers.readUtf8(reader)
            val defaultControlsPlacement = TitleBarControlsPlacement.entries.firstOrNull {
                it.name == placementName
            } ?: TitleBarControlsPlacement.TRAILING
            val prefersBlurredTranslucentOverlayTitleBar = reader.nextBoolean()
            val usesNativeOverlayTitleBarControls = reader.nextBoolean()

            val extensions = RemoteBinaryCodecHelpers.readStringList(reader).toSet()

            return RemoteClientCapabilitiesSnapshot(
                backendTarget = backend,
                viewportWidth = vpW,
                viewportHeight = vpH,
                displayDensityScale = density,
                supportsSystemMenuBar = sysMenuBar,
                supportsMultipleWindows = multiWin,
                titleCapabilities = TitleCapabilities(
                    isSupported = isSupported,
                    isEmulated = isEmulated,
                    supportsCustomTitleBar = supportsCustomTitleBar,
                    supportsCustomComponents = supportsCustomComponents,
                    supportsLeadingComponents = supportsLeadingComponents,
                    supportsCenterComponents = supportsCenterComponents,
                    supportsTrailingComponents = supportsTrailingComponents,
                    supportsEmbeddedMenuBar = supportsEmbeddedMenuBar,
                    supportsNavbarMenuBar = supportsNavbarMenuBar,
                    supportsWindowIcon = supportsWindowIcon,
                    supportsWindowTitle = supportsWindowTitle,
                    supportsMinimizeButton = supportsMinimizeButton,
                    supportsMaximizeButton = supportsMaximizeButton,
                    supportsCloseButton = supportsCloseButton,
                    supportsCollapseToggle = supportsCollapseToggle,
                    supportsControlsPlacement = supportsControlsPlacement,
                    supportsCustomHeight = supportsCustomHeight,
                    supportsSystemAeroOrBackdrop = supportsSystemAeroOrBackdrop,
                    isToolWindowTitleBar = isToolWindowTitleBar,
                    isTitleBarRequired = isTitleBarRequired,
                    titleBarRendersAsNavbar = titleBarRendersAsNavbar,
                    menuBarRendersAsNavbar = menuBarRendersAsNavbar,
                    menuBarMergesIntoTitleNavbar = menuBarMergesIntoTitleNavbar,
                    defaultControlsPlacement = defaultControlsPlacement,
                    prefersBlurredTranslucentOverlayTitleBar = prefersBlurredTranslucentOverlayTitleBar,
                    usesNativeOverlayTitleBarControls = usesNativeOverlayTitleBarControls
                ),
                supportedExtensions = extensions
            )
        }

        fun capture(
            window: IWindow? = null,
            factory: NativeFactory? = GenericUI.activeFactory,
            extensions: Set<String> = RemoteComponentRegistry.registeredExtensionKeys()
        ): RemoteClientCapabilitiesSnapshot {
            val size = window?.getWindowSize()
            val titleCaps = window?.titleCapabilities ?: factory?.defaultTitleCapabilities ?: TitleCapabilities()
            return RemoteClientCapabilitiesSnapshot(
                backendTarget = factory?.backendTarget ?: BackendTarget.Swing,
                viewportWidth = size?.width ?: 1280,
                viewportHeight = size?.height ?: 800,
                displayDensityScale = factory?.displayDensityScale ?: 1f,
                supportsSystemMenuBar = factory?.supportsSystemMenuBar ?: false,
                supportsMultipleWindows = factory?.supportsMultipleWindows ?: true,
                titleCapabilities = titleCaps,
                supportedExtensions = extensions
            )
        }
    }
}
