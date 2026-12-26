@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.desktop.canvas.DesktopCanvas2DNativeImpl
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.invoke
import kotlinx.cinterop.reinterpret
import platform.windows.GetDC
import platform.windows.GetDeviceCaps
import platform.windows.GetModuleHandleW
import platform.windows.GetProcAddress
import platform.windows.HWND
import platform.windows.IsWindow
import platform.windows.LOGPIXELSX
import platform.windows.ReleaseDC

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
) {
    override fun getDevicePixelRatio(): Float {
        val hwnd = nativeWidget.hwnd
        if (hwnd != null && IsWindow(hwnd) != 0) {
            val proc = resolveGetDpiForWindowProc()
            if (proc != null) {
                val dpi = proc.invoke(hwnd).toInt()
                if (dpi > 0) return dpi.toFloat() / 96f
            }
            val dc = GetDC(hwnd)
            if (dc != null) {
                try {
                    val px = GetDeviceCaps(dc, LOGPIXELSX)
                    if (px > 0) return px.toFloat() / 96f
                } finally {
                    ReleaseDC(hwnd, dc)
                }
            }
        }
        val screenDc = GetDC(null)
        if (screenDc != null) {
            try {
                val px = GetDeviceCaps(screenDc, LOGPIXELSX)
                if (px > 0) return px.toFloat() / 96f
            } finally {
                ReleaseDC(null, screenDc)
            }
        }
        return devicePixelRatioVal
    }

    private companion object {
        private var resolvedGetDpiForWindowProc: CPointer<CFunction<(HWND?) -> UInt>>? = null
        private var didLookupGetDpiForWindow: Boolean = false

        fun resolveGetDpiForWindowProc(): CPointer<CFunction<(HWND?) -> UInt>>? {
            if (!didLookupGetDpiForWindow) {
                didLookupGetDpiForWindow = true
                val user32 = GetModuleHandleW("user32.dll")
                if (user32 != null) {
                    resolvedGetDpiForWindowProc = GetProcAddress(user32, "GetDpiForWindow")
                        ?.reinterpret<CFunction<(HWND?) -> UInt>>()
                }
            }
            return resolvedGetDpiForWindowProc
        }
    }
}
