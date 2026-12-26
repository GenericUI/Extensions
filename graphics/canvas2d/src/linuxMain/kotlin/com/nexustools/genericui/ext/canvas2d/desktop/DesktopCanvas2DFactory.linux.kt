package com.nexustools.genericui.ext.canvas2d.desktop

import com.nexustools.genericui.desktop.canvas.DesktopCanvas2DNativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.linux.LinuxBackendRuntimeHooks
import com.nexustools.genericui.system.surface.SystemSurfaceWidgetHooks

internal actual fun createPlatformDesktopCanvas2DNativeImpl(
    initialWidth: Int,
    initialHeight: Int,
    preferVulkan: Boolean
): DesktopCanvas2DNativeImpl<*> {
    val descriptor = SystemSurfaceWidgetHooks.createInteractiveSurfaceHandle?.invoke("canvas-2d")
    val widget = descriptor?.handle as? DesktopNativeWidget
        ?: DesktopNativeWidget("Linux_Desktop", "Canvas2DSurface")
    val apiName = descriptor?.apiName?.takeIf { it.isNotEmpty() }
        ?: "Cairo 2D (cairo_t) + Pango"
    return DesktopCanvas2DNativeImpl(
        nativeWidget = widget,
        nativeApiName = apiName,
        initialWidth = initialWidth,
        initialHeight = initialHeight,
        preferVulkan = preferVulkan,
        devicePixelRatioResolver = {
            LinuxBackendRuntimeHooks.resolveDevicePixelRatio?.invoke(widget) ?: 1.0f
        }
    )
}
