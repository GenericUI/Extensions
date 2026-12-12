@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.canvas3d.remote

import com.nexustools.genericui.component.media.GLBackendKind
import com.nexustools.genericui.component.media.GLBlendEquation
import com.nexustools.genericui.component.media.GLBlendFactor
import com.nexustools.genericui.component.media.GLBuffer
import com.nexustools.genericui.component.media.GLBufferTarget
import com.nexustools.genericui.component.media.GLBufferUsage
import com.nexustools.genericui.component.media.GLCapability
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.component.media.GLCompareFunction
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.GLContextInfo
import com.nexustools.genericui.component.media.GLFaceSide
import com.nexustools.genericui.component.media.GLFramebuffer
import com.nexustools.genericui.component.media.GLFramebufferAttachment
import com.nexustools.genericui.component.media.GLFramebufferTarget
import com.nexustools.genericui.component.media.GLIndexType
import com.nexustools.genericui.component.media.GLPrimitive
import com.nexustools.genericui.component.media.GLProgram
import com.nexustools.genericui.component.media.GLReadFormat
import com.nexustools.genericui.component.media.GLShader
import com.nexustools.genericui.component.media.GLTexture
import com.nexustools.genericui.component.media.GLTextureFormat
import com.nexustools.genericui.component.media.GLTextureParameters
import com.nexustools.genericui.component.media.GLTextureTarget
import com.nexustools.genericui.component.media.GLUniformLocation
import com.nexustools.genericui.component.media.GLVertexAttribLayout
import com.nexustools.genericui.component.media.GLWinding
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import com.nexustools.genericui.ext.remote.protocol.RemoteBinaryCodecHelpers
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import kotlin.concurrent.atomics.AtomicInt

/**
 * Server-side [GLContext] streaming binary GL shader, buffer, uniform, and draw calls
 * to the client's real GPU [com.nexustools.genericui.component.media.Canvas3D].
 */
class RemoteGLContext(
    private val componentId: String,
    private val session: RemoteServerSessionBridge
) : GLContext {

    private val handleSeq = AtomicInt(1)
    private val encoder = Canvas3DRemoteCommandEncoder()
    private val attribLocationsByProgram = linkedMapOf<Int, LinkedHashMap<String, Int>>()

    override val contextInfo: GLContextInfo = GLContextInfo(
        backend = GLBackendKind.WEBGL2,
        acceleration = GpuAcceleration.HARDWARE,
        renderer = "GenericUI Remote GL Command Stream"
    )

    fun flushBatch() {
        if (!encoder.hasPending) return
        session.emitExtensionCommand(
            extensionKey = Canvas3DRemoteExtension.EXTENSION_KEY,
            componentId = componentId,
            payload = encoder.drainBatch()
        )
    }

    override fun viewport(x: Int, y: Int, width: Int, height: Int) {
        encoder.writeOp(Canvas3DRemoteCommandOp.VIEWPORT) {
            it.writeInt(x); it.writeInt(y); it.writeInt(width); it.writeInt(height)
        }
    }

    override fun scissor(x: Int, y: Int, width: Int, height: Int) {
        encoder.writeOp(Canvas3DRemoteCommandOp.SCISSOR) {
            it.writeInt(x); it.writeInt(y); it.writeInt(width); it.writeInt(height)
        }
    }

    override fun clearColor(r: Float, g: Float, b: Float, a: Float) {
        encoder.writeOp(Canvas3DRemoteCommandOp.CLEAR_COLOR) {
            it.writeFloat(r); it.writeFloat(g); it.writeFloat(b); it.writeFloat(a)
        }
    }

    override fun clearDepth(depth: Float) {
        encoder.writeOp(Canvas3DRemoteCommandOp.CLEAR_DEPTH) { it.writeFloat(depth) }
    }

    override fun clearStencil(stencil: Int) {
        encoder.writeOp(Canvas3DRemoteCommandOp.CLEAR_STENCIL) { it.writeInt(stencil) }
    }

    override fun clear(buffers: Set<GLClearBuffer>) {
        encoder.writeOp(Canvas3DRemoteCommandOp.CLEAR) {
            RemoteBinaryCodecHelpers.writeStringList(it, buffers.map { b -> b.name })
        }
    }

    override fun enable(capability: GLCapability) {
        encoder.writeOp(Canvas3DRemoteCommandOp.ENABLE) { RemoteBinaryCodecHelpers.writeUtf8(it, capability.name) }
    }

    override fun disable(capability: GLCapability) {
        encoder.writeOp(Canvas3DRemoteCommandOp.DISABLE) { RemoteBinaryCodecHelpers.writeUtf8(it, capability.name) }
    }

    override fun blendFunc(sfactor: GLBlendFactor, dfactor: GLBlendFactor) {
        encoder.writeOp(Canvas3DRemoteCommandOp.BLEND_FUNC) {
            RemoteBinaryCodecHelpers.writeUtf8(it, sfactor.name)
            RemoteBinaryCodecHelpers.writeUtf8(it, dfactor.name)
        }
    }

    override fun blendFuncSeparate(srcRGB: GLBlendFactor, dstRGB: GLBlendFactor, srcAlpha: GLBlendFactor, dstAlpha: GLBlendFactor) {
        encoder.writeOp(Canvas3DRemoteCommandOp.BLEND_FUNC_SEPARATE) {
            RemoteBinaryCodecHelpers.writeUtf8(it, srcRGB.name)
            RemoteBinaryCodecHelpers.writeUtf8(it, dstRGB.name)
            RemoteBinaryCodecHelpers.writeUtf8(it, srcAlpha.name)
            RemoteBinaryCodecHelpers.writeUtf8(it, dstAlpha.name)
        }
    }

    override fun blendEquation(mode: GLBlendEquation) {
        encoder.writeOp(Canvas3DRemoteCommandOp.BLEND_EQUATION) { RemoteBinaryCodecHelpers.writeUtf8(it, mode.name) }
    }

    override fun depthFunc(func: GLCompareFunction) {
        encoder.writeOp(Canvas3DRemoteCommandOp.DEPTH_FUNC) { RemoteBinaryCodecHelpers.writeUtf8(it, func.name) }
    }

    override fun depthMask(flag: Boolean) {
        encoder.writeOp(Canvas3DRemoteCommandOp.DEPTH_MASK) { it.writeBoolean(flag) }
    }

    override fun cullFace(mode: GLFaceSide) {
        encoder.writeOp(Canvas3DRemoteCommandOp.CULL_FACE) { RemoteBinaryCodecHelpers.writeUtf8(it, mode.name) }
    }

    override fun frontFace(mode: GLWinding) {
        encoder.writeOp(Canvas3DRemoteCommandOp.FRONT_FACE) { RemoteBinaryCodecHelpers.writeUtf8(it, mode.name) }
    }

    override fun createShader(type: ShaderType, source: String): GLShader {
        val id = handleSeq.fetchAndAdd(1)
        encoder.writeOp(Canvas3DRemoteCommandOp.CREATE_SHADER) {
            it.writeInt(id)
            RemoteBinaryCodecHelpers.writeUtf8(it, type.name)
            RemoteBinaryCodecHelpers.writeUtf8(it, source)
        }
        return GLShader(id = id, type = type)
    }

    override fun deleteShader(shader: GLShader) {
        encoder.writeOp(Canvas3DRemoteCommandOp.DELETE_SHADER) { it.writeInt(shader.id) }
    }

    override fun createProgram(vertexShader: GLShader, fragmentShader: GLShader): GLProgram {
        val id = handleSeq.fetchAndAdd(1)
        encoder.writeOp(Canvas3DRemoteCommandOp.CREATE_PROGRAM) {
            it.writeInt(id); it.writeInt(vertexShader.id); it.writeInt(fragmentShader.id)
        }
        return GLProgram(id = id)
    }

    override fun useProgram(program: GLProgram?) {
        encoder.writeOp(Canvas3DRemoteCommandOp.USE_PROGRAM) { it.writeInt(program?.id ?: -1) }
    }

    override fun deleteProgram(program: GLProgram) {
        attribLocationsByProgram.remove(program.id)
        encoder.writeOp(Canvas3DRemoteCommandOp.DELETE_PROGRAM) { it.writeInt(program.id) }
    }

    override fun getAttribLocation(program: GLProgram, name: String): Int {
        val programAttribs = attribLocationsByProgram.getOrPut(program.id) { linkedMapOf() }
        programAttribs[name]?.let { return it }
        val location = programAttribs.size
        programAttribs[name] = location
        encoder.writeOp(Canvas3DRemoteCommandOp.REGISTER_ATTRIB) {
            it.writeInt(location)
            it.writeInt(program.id)
            RemoteBinaryCodecHelpers.writeUtf8(it, name)
        }
        return location
    }

    override fun getUniformLocation(program: GLProgram, name: String): GLUniformLocation {
        val id = handleSeq.fetchAndAdd(1)
        encoder.writeOp(Canvas3DRemoteCommandOp.REGISTER_UNIFORM) {
            it.writeInt(id); it.writeInt(program.id); RemoteBinaryCodecHelpers.writeUtf8(it, name)
        }
        return GLUniformLocation(id = id, name = name)
    }

    override fun uniform1i(location: GLUniformLocation, v0: Int) {
        encoder.writeOp(Canvas3DRemoteCommandOp.UNIFORM_1I) { it.writeInt(location.id); it.writeInt(v0) }
    }

    override fun uniform1f(location: GLUniformLocation, v0: Float) {
        encoder.writeOp(Canvas3DRemoteCommandOp.UNIFORM_1F) { it.writeInt(location.id); it.writeFloat(v0) }
    }

    override fun uniform2f(location: GLUniformLocation, v0: Float, v1: Float) {
        encoder.writeOp(Canvas3DRemoteCommandOp.UNIFORM_2F) {
            it.writeInt(location.id); it.writeFloat(v0); it.writeFloat(v1)
        }
    }

    override fun uniform3f(location: GLUniformLocation, v0: Float, v1: Float, v2: Float) {
        encoder.writeOp(Canvas3DRemoteCommandOp.UNIFORM_3F) {
            it.writeInt(location.id); it.writeFloat(v0); it.writeFloat(v1); it.writeFloat(v2)
        }
    }

    override fun uniform4f(location: GLUniformLocation, v0: Float, v1: Float, v2: Float, v3: Float) {
        encoder.writeOp(Canvas3DRemoteCommandOp.UNIFORM_4F) {
            it.writeInt(location.id); it.writeFloat(v0); it.writeFloat(v1); it.writeFloat(v2); it.writeFloat(v3)
        }
    }

    override fun uniformMatrix3fv(location: GLUniformLocation, transpose: Boolean, values: FloatArray) {
        encoder.writeOp(Canvas3DRemoteCommandOp.UNIFORM_MAT3) {
            it.writeInt(location.id); it.writeBoolean(transpose); it.writeInt(values.size)
            for (v in values) it.writeFloat(v)
        }
    }

    override fun uniformMatrix4fv(location: GLUniformLocation, transpose: Boolean, values: FloatArray) {
        encoder.writeOp(Canvas3DRemoteCommandOp.UNIFORM_MAT4) {
            it.writeInt(location.id); it.writeBoolean(transpose); it.writeInt(values.size)
            for (v in values) it.writeFloat(v)
        }
    }

    override fun createBuffer(): GLBuffer {
        val id = handleSeq.fetchAndAdd(1)
        encoder.writeOp(Canvas3DRemoteCommandOp.CREATE_BUFFER) { it.writeInt(id) }
        return GLBuffer(id = id)
    }

    override fun bindBuffer(target: GLBufferTarget, buffer: GLBuffer?) {
        encoder.writeOp(Canvas3DRemoteCommandOp.BIND_BUFFER) {
            RemoteBinaryCodecHelpers.writeUtf8(it, target.name); it.writeInt(buffer?.id ?: -1)
        }
    }

    override fun bufferData(target: GLBufferTarget, data: FloatArray, usage: GLBufferUsage) {
        encoder.writeOp(Canvas3DRemoteCommandOp.BUFFER_DATA_FLOAT) {
            RemoteBinaryCodecHelpers.writeUtf8(it, target.name)
            RemoteBinaryCodecHelpers.writeUtf8(it, usage.name)
            it.writeInt(data.size)
            for (v in data) it.writeFloat(v)
        }
    }

    override fun bufferData(target: GLBufferTarget, data: IntArray, usage: GLBufferUsage) {
        encoder.writeOp(Canvas3DRemoteCommandOp.BUFFER_DATA_INT) {
            RemoteBinaryCodecHelpers.writeUtf8(it, target.name)
            RemoteBinaryCodecHelpers.writeUtf8(it, usage.name)
            it.writeInt(data.size)
            for (v in data) it.writeInt(v)
        }
    }

    override fun bufferData(target: GLBufferTarget, data: ShortArray, usage: GLBufferUsage) {
        encoder.writeOp(Canvas3DRemoteCommandOp.BUFFER_DATA_SHORT) {
            RemoteBinaryCodecHelpers.writeUtf8(it, target.name)
            RemoteBinaryCodecHelpers.writeUtf8(it, usage.name)
            it.writeInt(data.size)
            for (v in data) it.writeShort(v)
        }
    }

    override fun bufferData(target: GLBufferTarget, data: ByteArray, usage: GLBufferUsage) {
        encoder.writeOp(Canvas3DRemoteCommandOp.BUFFER_DATA_BYTE) {
            RemoteBinaryCodecHelpers.writeUtf8(it, target.name)
            RemoteBinaryCodecHelpers.writeUtf8(it, usage.name)
            RemoteBinaryCodecHelpers.writeByteArray(it, data)
        }
    }

    override fun deleteBuffer(buffer: GLBuffer) {
        encoder.writeOp(Canvas3DRemoteCommandOp.DELETE_BUFFER) { it.writeInt(buffer.id) }
    }

    override fun enableVertexAttribArray(index: Int) {
        encoder.writeOp(Canvas3DRemoteCommandOp.ENABLE_VERTEX_ATTRIB) { it.writeInt(index) }
    }

    override fun disableVertexAttribArray(index: Int) {
        encoder.writeOp(Canvas3DRemoteCommandOp.DISABLE_VERTEX_ATTRIB) { it.writeInt(index) }
    }

    override fun vertexAttribPointer(layout: GLVertexAttribLayout) {
        encoder.writeOp(Canvas3DRemoteCommandOp.VERTEX_ATTRIB_POINTER) {
            it.writeInt(layout.index); it.writeInt(layout.size)
            RemoteBinaryCodecHelpers.writeUtf8(it, layout.type.name)
            it.writeBoolean(layout.normalized); it.writeInt(layout.stride); it.writeInt(layout.offset)
        }
    }

    override fun createTexture(): GLTexture {
        val id = handleSeq.fetchAndAdd(1)
        encoder.writeOp(Canvas3DRemoteCommandOp.CREATE_TEXTURE) { it.writeInt(id) }
        return GLTexture(id = id)
    }

    override fun bindTexture(target: GLTextureTarget, texture: GLTexture?) {
        encoder.writeOp(Canvas3DRemoteCommandOp.BIND_TEXTURE) {
            RemoteBinaryCodecHelpers.writeUtf8(it, target.name); it.writeInt(texture?.id ?: -1)
        }
    }

    override fun activeTexture(unit: Int) {
        encoder.writeOp(Canvas3DRemoteCommandOp.ACTIVE_TEXTURE) { it.writeInt(unit) }
    }

    override fun texImage2D(
        target: GLTextureTarget,
        level: Int,
        format: GLTextureFormat,
        width: Int,
        height: Int,
        bytes: ByteArray?
    ) {
        encoder.writeOp(Canvas3DRemoteCommandOp.TEX_IMAGE_2D) {
            RemoteBinaryCodecHelpers.writeUtf8(it, target.name)
            it.writeInt(level)
            RemoteBinaryCodecHelpers.writeUtf8(it, format.name)
            it.writeInt(width); it.writeInt(height)
            it.writeBoolean(bytes != null)
            if (bytes != null) RemoteBinaryCodecHelpers.writeByteArray(it, bytes)
        }
    }

    override fun texParameters(target: GLTextureTarget, params: GLTextureParameters) {
        encoder.writeOp(Canvas3DRemoteCommandOp.TEX_PARAMETERS) {
            RemoteBinaryCodecHelpers.writeUtf8(it, target.name)
            RemoteBinaryCodecHelpers.writeUtf8(it, params.minFilter.name)
            RemoteBinaryCodecHelpers.writeUtf8(it, params.magFilter.name)
            RemoteBinaryCodecHelpers.writeUtf8(it, params.wrapS.name)
            RemoteBinaryCodecHelpers.writeUtf8(it, params.wrapT.name)
        }
    }

    override fun generateMipmap(target: GLTextureTarget) {
        encoder.writeOp(Canvas3DRemoteCommandOp.GENERATE_MIPMAP) { RemoteBinaryCodecHelpers.writeUtf8(it, target.name) }
    }

    override fun deleteTexture(texture: GLTexture) {
        encoder.writeOp(Canvas3DRemoteCommandOp.DELETE_TEXTURE) { it.writeInt(texture.id) }
    }

    override fun createFramebuffer(): GLFramebuffer {
        val id = handleSeq.fetchAndAdd(1)
        encoder.writeOp(Canvas3DRemoteCommandOp.CREATE_FRAMEBUFFER) { it.writeInt(id) }
        return GLFramebuffer(id = id)
    }

    override fun bindFramebuffer(target: GLFramebufferTarget, framebuffer: GLFramebuffer?) {
        encoder.writeOp(Canvas3DRemoteCommandOp.BIND_FRAMEBUFFER) {
            RemoteBinaryCodecHelpers.writeUtf8(it, target.name)
            it.writeInt(framebuffer?.id ?: -1)
        }
    }

    override fun framebufferTexture2D(
        target: GLFramebufferTarget,
        attachment: GLFramebufferAttachment,
        textarget: GLTextureTarget,
        texture: GLTexture,
        level: Int
    ) {
        encoder.writeOp(Canvas3DRemoteCommandOp.FRAMEBUFFER_TEXTURE_2D) {
            RemoteBinaryCodecHelpers.writeUtf8(it, target.name)
            RemoteBinaryCodecHelpers.writeUtf8(it, attachment.name)
            RemoteBinaryCodecHelpers.writeUtf8(it, textarget.name)
            it.writeInt(texture.id)
            it.writeInt(level)
        }
    }

    override fun deleteFramebuffer(framebuffer: GLFramebuffer) {
        encoder.writeOp(Canvas3DRemoteCommandOp.DELETE_FRAMEBUFFER) { it.writeInt(framebuffer.id) }
    }

    override fun drawArrays(mode: GLPrimitive, first: Int, count: Int) {
        encoder.writeOp(Canvas3DRemoteCommandOp.DRAW_ARRAYS) {
            RemoteBinaryCodecHelpers.writeUtf8(it, mode.name); it.writeInt(first); it.writeInt(count)
        }
    }

    override fun drawElements(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int) {
        encoder.writeOp(Canvas3DRemoteCommandOp.DRAW_ELEMENTS) {
            RemoteBinaryCodecHelpers.writeUtf8(it, mode.name); it.writeInt(count)
            RemoteBinaryCodecHelpers.writeUtf8(it, type.name); it.writeInt(offset)
        }
    }

    override fun drawArraysInstanced(mode: GLPrimitive, first: Int, count: Int, instanceCount: Int) {
        encoder.writeOp(Canvas3DRemoteCommandOp.DRAW_ARRAYS_INSTANCED) {
            RemoteBinaryCodecHelpers.writeUtf8(it, mode.name); it.writeInt(first); it.writeInt(count); it.writeInt(instanceCount)
        }
    }

    override fun drawElementsInstanced(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int, instanceCount: Int) {
        encoder.writeOp(Canvas3DRemoteCommandOp.DRAW_ELEMENTS_INSTANCED) {
            RemoteBinaryCodecHelpers.writeUtf8(it, mode.name); it.writeInt(count)
            RemoteBinaryCodecHelpers.writeUtf8(it, type.name); it.writeInt(offset); it.writeInt(instanceCount)
        }
    }

    override fun readPixels(x: Int, y: Int, width: Int, height: Int, format: GLReadFormat): ByteArray {
        throw UnsupportedBackendCapabilityException("canvas3d.readPixels", "Remote")
    }

    override fun finish() {
        encoder.writeOp(Canvas3DRemoteCommandOp.FINISH)
        flushBatch()
    }

    override fun flush() {
        encoder.writeOp(Canvas3DRemoteCommandOp.FLUSH)
        flushBatch()
    }
}
