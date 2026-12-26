package com.nexustools.genericui.macos

import com.nexustools.genericui.desktop.canvas.DesktopCanvas2DNativeImpl
import platform.AppKit.NSScreen

/**
 * macOS CoreGraphics (`CGContextRef` + CoreText `CTLineRef`) implementation of
 * [com.nexustools.genericui.nativeimpl.media.Canvas2DNativeImpl] synchronized with `CADisplayLink` / `CVDisplayLink`.
 */
internal class MacosCanvas2DNativeImpl(
    initialWidth: Int = 800,
    initialHeight: Int = 600,
    preferVulkan: Boolean = true
) : DesktopCanvas2DNativeImpl<MacosViewHandle>(
    nativeWidget = MacosViewHandle("GenericUICoreGraphicsView"),
    nativeApiName = "CoreGraphics (CGContextRef) + CoreText",
    initialWidth = initialWidth,
    initialHeight = initialHeight,
    preferVulkan = preferVulkan
) {
    override fun getDevicePixelRatio(): Float {
        val win = nativeWidget.nsView?.window ?: nativeWidget.nsWindow
        val scale = win?.backingScaleFactor
            ?: NSScreen.mainScreen?.backingScaleFactor
            ?: devicePixelRatioVal.toDouble()
        return if (scale.isFinite() && scale > 0.0) scale.toFloat() else devicePixelRatioVal
    }
}
