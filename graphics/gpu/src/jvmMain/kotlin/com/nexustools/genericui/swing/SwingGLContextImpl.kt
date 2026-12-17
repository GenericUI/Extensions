package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.GLBackendKind
import com.nexustools.genericui.component.media.GLContextAttributes
import com.nexustools.genericui.component.media.GLContextInfo
import com.nexustools.genericui.component.media.GLContextVersion
import com.nexustools.genericui.component.media.GLShadingLanguage
import com.nexustools.genericui.desktop.canvas.DesktopGLContextImpl
import com.nexustools.genericui.ext.gpu.GpuAcceleration

/**
 * Swing/JVM CPU software implementation of [com.nexustools.genericui.component.media.GLContext]
 * delegating rendering to [DesktopGLContextImpl].
 */
class SwingGLContextImpl(
    config: GLContextAttributes = GLContextAttributes(),
    initialWidth: Int = 800,
    initialHeight: Int = 600,
    @Suppress("UNUSED_PARAMETER")
    acceleration: GpuAcceleration = GpuAcceleration.SOFTWARE
) : DesktopGLContextImpl(
    config = config,
    initialWidth = initialWidth,
    initialHeight = initialHeight,
    contextInfo = GLContextInfo(
        backend = GLBackendKind.LWJGL_EGL,
        version = config.version,
        shadingLanguage = when (config.version) {
            GLContextVersion.ES_3_0 -> GLShadingLanguage.GLSL_ES_300
            GLContextVersion.ES_3_1 -> GLShadingLanguage.GLSL_ES_310
            GLContextVersion.ES_3_2 -> GLShadingLanguage.GLSL_ES_320
        },
        acceleration = GpuAcceleration.SOFTWARE,
        renderer = "GenericUI Software GLES 3.0",
        vendor = "LWJGL / GenericUI"
    )
) {
    val lwjglAvailable: Boolean = isLwjglGlAvailable()

    companion object {
        fun isLwjglGlAvailable(): Boolean = try {
            Class.forName("org.lwjgl.opengl.GL")
            true
        } catch (_: ClassNotFoundException) {
            false
        } catch (_: LinkageError) {
            false
        }
    }
}
