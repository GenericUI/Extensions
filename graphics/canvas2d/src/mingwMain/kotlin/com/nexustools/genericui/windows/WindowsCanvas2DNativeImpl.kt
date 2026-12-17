@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.desktop.canvas.DesktopCanvas2DNativeImpl

/**
 * Windows Direct2D (`ID2D1Factory1` / `ID2D1DeviceContext` + DirectWrite `IDWriteFactory`)
 * implementation of [com.nexustools.genericui.nativeimpl.media.Canvas2DNativeImpl] synchronized with `DwmFlush()` VBlank.
 */
internal class WindowsCanvas2DNativeImpl(
    initialWidth: Int = 800,
    initialHeight: Int = 600,
    preferVulkan: Boolean = true
) : DesktopCanvas2DNativeImpl<Win32HwndHandle>(
    nativeWidget = Win32HwndHandle("GenericUIDirect2DCanvasW"),
    nativeApiName = "Direct2D 1.1 + DirectWrite",
    initialWidth = initialWidth,
    initialHeight = initialHeight,
    preferVulkan = preferVulkan
)
