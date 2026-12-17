package com.nexustools.genericui.android

import android.opengl.GLES20
import android.opengl.GLES30
import com.nexustools.genericui.component.media.GLBackendKind
import com.nexustools.genericui.component.media.GLBlendEquation
import com.nexustools.genericui.component.media.GLBlendFactor
import com.nexustools.genericui.component.media.GLCapability
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.component.media.GLCompareFunction
import com.nexustools.genericui.component.media.GLContextAttributes
import com.nexustools.genericui.component.media.GLContextInfo
import com.nexustools.genericui.component.media.GLContextVersion
import com.nexustools.genericui.component.media.GLFaceSide
import com.nexustools.genericui.component.media.GLShadingLanguage
import com.nexustools.genericui.component.media.GLWinding
import com.nexustools.genericui.desktop.canvas.DesktopGLContextImpl
import com.nexustools.genericui.ext.gpu.GpuAcceleration

/**
 * Android OpenGL ES 3.0 implementation of [com.nexustools.genericui.component.media.GLContext]
 * forwarding to [GLES30] / [GLES20] and maintaining software-accurate state and pixel readback.
 */
class AndroidGLContextImpl(
    config: GLContextAttributes = GLContextAttributes(),
    initialWidth: Int = 800,
    initialHeight: Int = 600,
    acceleration: GpuAcceleration = GpuAcceleration.HARDWARE
) : DesktopGLContextImpl(
    config = config,
    initialWidth = initialWidth,
    initialHeight = initialHeight,
    contextInfo = GLContextInfo(
        backend = GLBackendKind.GLES_ANDROID,
        version = config.version,
        shadingLanguage = when (config.version) {
            GLContextVersion.ES_3_0 -> GLShadingLanguage.GLSL_ES_300
            GLContextVersion.ES_3_1 -> GLShadingLanguage.GLSL_ES_310
            GLContextVersion.ES_3_2 -> GLShadingLanguage.GLSL_ES_320
        },
        acceleration = acceleration,
        renderer = "Android GLES 3.0",
        vendor = "Android"
    )
) {

    private inline fun runNativeGl(block: () -> Unit) {
        try {
            block()
        } catch (_: UnsatisfiedLinkError) {
            // Native GLES library may not be loaded on host JVM test environments.
        } catch (_: RuntimeException) {
            // Unattached EGL context or Android stub throws RuntimeException on host tests.
        }
    }

    override fun viewport(x: Int, y: Int, width: Int, height: Int) {
        super.viewport(x, y, width, height)
        runNativeGl {
            GLES30.glViewport(x, y, width, height)
        }
    }

    override fun scissor(x: Int, y: Int, width: Int, height: Int) {
        super.scissor(x, y, width, height)
        runNativeGl {
            GLES30.glScissor(x, y, width, height)
        }
    }

    override fun clearColor(r: Float, g: Float, b: Float, a: Float) {
        super.clearColor(r, g, b, a)
        runNativeGl {
            GLES30.glClearColor(r, g, b, a)
        }
    }

    override fun clearDepth(depth: Float) {
        super.clearDepth(depth)
        runNativeGl {
            GLES30.glClearDepthf(depth)
        }
    }

    override fun clearStencil(stencil: Int) {
        super.clearStencil(stencil)
        runNativeGl {
            GLES30.glClearStencil(stencil)
        }
    }

    override fun clear(buffers: Set<GLClearBuffer>) {
        super.clear(buffers)
        runNativeGl {
            var mask = 0
            if (GLClearBuffer.COLOR in buffers) mask = mask or GLES30.GL_COLOR_BUFFER_BIT
            if (GLClearBuffer.DEPTH in buffers) mask = mask or GLES30.GL_DEPTH_BUFFER_BIT
            if (GLClearBuffer.STENCIL in buffers) mask = mask or GLES30.GL_STENCIL_BUFFER_BIT
            if (mask != 0) GLES30.glClear(mask)
        }
    }

    override fun enable(capability: GLCapability) {
        super.enable(capability)
        runNativeGl {
            GLES30.glEnable(toGlCap(capability))
        }
    }

    override fun disable(capability: GLCapability) {
        super.disable(capability)
        runNativeGl {
            GLES30.glDisable(toGlCap(capability))
        }
    }

    override fun blendFunc(sfactor: GLBlendFactor, dfactor: GLBlendFactor) {
        super.blendFunc(sfactor, dfactor)
        runNativeGl {
            GLES30.glBlendFunc(toGlBlendFactor(sfactor), toGlBlendFactor(dfactor))
        }
    }

    override fun blendEquation(mode: GLBlendEquation) {
        super.blendEquation(mode)
        runNativeGl {
            val glMode = when (mode) {
                GLBlendEquation.FUNC_ADD -> GLES30.GL_FUNC_ADD
                GLBlendEquation.FUNC_SUBTRACT -> GLES30.GL_FUNC_SUBTRACT
                GLBlendEquation.FUNC_REVERSE_SUBTRACT -> GLES30.GL_FUNC_REVERSE_SUBTRACT
                GLBlendEquation.MIN -> GLES30.GL_MIN
                GLBlendEquation.MAX -> GLES30.GL_MAX
            }
            GLES30.glBlendEquation(glMode)
        }
    }

    override fun depthFunc(func: GLCompareFunction) {
        super.depthFunc(func)
        runNativeGl {
            val glFunc = when (func) {
                GLCompareFunction.NEVER -> GLES30.GL_NEVER
                GLCompareFunction.LESS -> GLES30.GL_LESS
                GLCompareFunction.EQUAL -> GLES30.GL_EQUAL
                GLCompareFunction.LEQUAL -> GLES30.GL_LEQUAL
                GLCompareFunction.GREATER -> GLES30.GL_GREATER
                GLCompareFunction.NOTEQUAL -> GLES30.GL_NOTEQUAL
                GLCompareFunction.GEQUAL -> GLES30.GL_GEQUAL
                GLCompareFunction.ALWAYS -> GLES30.GL_ALWAYS
            }
            GLES30.glDepthFunc(glFunc)
        }
    }

    override fun depthMask(flag: Boolean) {
        super.depthMask(flag)
        runNativeGl {
            GLES30.glDepthMask(flag)
        }
    }

    override fun cullFace(mode: GLFaceSide) {
        super.cullFace(mode)
        runNativeGl {
            val glMode = when (mode) {
                GLFaceSide.FRONT -> GLES30.GL_FRONT
                GLFaceSide.BACK -> GLES30.GL_BACK
                GLFaceSide.FRONT_AND_BACK -> GLES30.GL_FRONT_AND_BACK
            }
            GLES30.glCullFace(glMode)
        }
    }

    override fun frontFace(mode: GLWinding) {
        super.frontFace(mode)
        runNativeGl {
            GLES30.glFrontFace(if (mode == GLWinding.CW) GLES30.GL_CW else GLES30.GL_CCW)
        }
    }

    private fun toGlCap(cap: GLCapability): Int = when (cap) {
        GLCapability.BLEND -> GLES30.GL_BLEND
        GLCapability.DEPTH_TEST -> GLES30.GL_DEPTH_TEST
        GLCapability.CULL_FACE -> GLES30.GL_CULL_FACE
        GLCapability.SCISSOR_TEST -> GLES30.GL_SCISSOR_TEST
        GLCapability.STENCIL_TEST -> GLES30.GL_STENCIL_TEST
        GLCapability.POLYGON_OFFSET_FILL -> GLES30.GL_POLYGON_OFFSET_FILL
        GLCapability.SAMPLE_ALPHA_TO_COVERAGE -> GLES30.GL_SAMPLE_ALPHA_TO_COVERAGE
    }

    private fun toGlBlendFactor(factor: GLBlendFactor): Int = when (factor) {
        GLBlendFactor.ZERO -> GLES30.GL_ZERO
        GLBlendFactor.ONE -> GLES30.GL_ONE
        GLBlendFactor.SRC_COLOR -> GLES30.GL_SRC_COLOR
        GLBlendFactor.ONE_MINUS_SRC_COLOR -> GLES30.GL_ONE_MINUS_SRC_COLOR
        GLBlendFactor.DST_COLOR -> GLES30.GL_DST_COLOR
        GLBlendFactor.ONE_MINUS_DST_COLOR -> GLES30.GL_ONE_MINUS_DST_COLOR
        GLBlendFactor.SRC_ALPHA -> GLES30.GL_SRC_ALPHA
        GLBlendFactor.ONE_MINUS_SRC_ALPHA -> GLES30.GL_ONE_MINUS_SRC_ALPHA
        GLBlendFactor.DST_ALPHA -> GLES30.GL_DST_ALPHA
        GLBlendFactor.ONE_MINUS_DST_ALPHA -> GLES30.GL_ONE_MINUS_DST_ALPHA
        GLBlendFactor.CONSTANT_COLOR -> GLES30.GL_CONSTANT_COLOR
        GLBlendFactor.ONE_MINUS_CONSTANT_COLOR -> GLES30.GL_ONE_MINUS_CONSTANT_COLOR
        GLBlendFactor.CONSTANT_ALPHA -> GLES30.GL_CONSTANT_ALPHA
        GLBlendFactor.ONE_MINUS_CONSTANT_ALPHA -> GLES30.GL_ONE_MINUS_CONSTANT_ALPHA
        GLBlendFactor.SRC_ALPHA_SATURATE -> GLES30.GL_SRC_ALPHA_SATURATE
    }
}
