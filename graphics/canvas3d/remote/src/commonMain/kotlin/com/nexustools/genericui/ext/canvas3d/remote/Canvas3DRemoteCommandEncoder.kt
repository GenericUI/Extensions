package com.nexustools.genericui.ext.canvas3d.remote

import com.nexustools.genericui.component.media.GLBlendEquation
import com.nexustools.genericui.component.media.GLBlendFactor
import com.nexustools.genericui.component.media.GLBuffer
import com.nexustools.genericui.component.media.GLBufferTarget
import com.nexustools.genericui.component.media.GLBufferUsage
import com.nexustools.genericui.component.media.GLCapability
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.component.media.GLCompareFunction
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.GLDataType
import com.nexustools.genericui.component.media.GLFaceSide
import com.nexustools.genericui.component.media.GLFramebuffer
import com.nexustools.genericui.component.media.GLFramebufferAttachment
import com.nexustools.genericui.component.media.GLFramebufferTarget
import com.nexustools.genericui.component.media.GLIndexType
import com.nexustools.genericui.component.media.GLPrimitive
import com.nexustools.genericui.component.media.GLProgram
import com.nexustools.genericui.component.media.GLShader
import com.nexustools.genericui.component.media.GLTexture
import com.nexustools.genericui.component.media.GLTextureFilter
import com.nexustools.genericui.component.media.GLTextureFormat
import com.nexustools.genericui.component.media.GLTextureParameters
import com.nexustools.genericui.component.media.GLTextureTarget
import com.nexustools.genericui.component.media.GLTextureWrap
import com.nexustools.genericui.component.media.GLUniformLocation
import com.nexustools.genericui.component.media.GLVertexAttribLayout
import com.nexustools.genericui.component.media.GLWinding
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.ext.remote.protocol.RemoteBinaryCodecHelpers
import com.nexustools.knode.codecs.ByteOrder
import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer

/**
 * Stateful binary encoder and client-side replayer for batched OpenGL ES draw & shader commands
 * (zero rendered pixel or framebuffer streaming).
 */
class Canvas3DRemoteCommandEncoder {
    private var buffer = WritableByteBuffer(initialCapacity = 512, byteOrder = ByteOrder.BIG_ENDIAN)
    private var opCount: Int = 0

    val hasPending: Boolean get() = opCount > 0

    fun writeOp(op: Canvas3DRemoteCommandOp, writerBlock: (WritableByteBuffer) -> Unit = {}) {
        buffer.writeByte(op.code)
        writerBlock(buffer)
        opCount++
    }

    fun drainBatch(): ByteArray {
        val out = WritableByteBuffer(initialCapacity = buffer.size + 4, byteOrder = ByteOrder.BIG_ENDIAN)
        out.writeInt(opCount)
        val raw = buffer.toByteArray()
        out.writeBytes(raw, 0, raw.size)
        buffer = WritableByteBuffer(initialCapacity = 512, byteOrder = ByteOrder.BIG_ENDIAN)
        opCount = 0
        return out.toByteArray()
    }

    class ClientGlHandleTable {
        val shaders = linkedMapOf<Int, GLShader>()
        val programs = linkedMapOf<Int, GLProgram>()
        val buffers = linkedMapOf<Int, GLBuffer>()
        val textures = linkedMapOf<Int, GLTexture>()
        val framebuffers = linkedMapOf<Int, GLFramebuffer>()
        val uniforms = linkedMapOf<Int, GLUniformLocation?>()
        val attribsByProgram = linkedMapOf<Int, MutableMap<Int, Int>>()
        val fallbackAttribLocations = linkedMapOf<Int, Int>()
        var activeProgramServerId: Int? = null

        fun resolveAttribLocation(serverLocation: Int): Int {
            val activeId = activeProgramServerId
            if (activeId != null) {
                attribsByProgram[activeId]?.get(serverLocation)?.let { return it }
            }
            return fallbackAttribLocations[serverLocation] ?: serverLocation
        }
    }

    companion object {
        private fun <T : Enum<T>> readEnum(
            reader: ReadableByteBuffer,
            entries: Iterable<T>
        ): T {
            val name = RemoteBinaryCodecHelpers.readUtf8(reader)
            return entries.first { it.name == name }
        }

        private fun <T : Enum<T>> readEnumOrNull(
            reader: ReadableByteBuffer,
            entries: Iterable<T>
        ): T? {
            val name = RemoteBinaryCodecHelpers.readUtf8(reader)
            return entries.firstOrNull { it.name == name }
        }

        fun replayBatch(
            payload: ByteArray,
            gl: GLContext,
            handles: ClientGlHandleTable,
            onFlushOrFinish: () -> Unit = {}
        ): Int {
            val reader = ReadableByteBuffer(payload, ByteOrder.BIG_ENDIAN)
            val count = reader.nextInt()
            for (i in 0 until count) {
                when (Canvas3DRemoteCommandOp.fromCode(reader.nextByte())) {
                    Canvas3DRemoteCommandOp.VIEWPORT -> gl.viewport(
                        reader.nextInt(), reader.nextInt(), reader.nextInt(), reader.nextInt()
                    )
                    Canvas3DRemoteCommandOp.SCISSOR -> gl.scissor(
                        reader.nextInt(), reader.nextInt(), reader.nextInt(), reader.nextInt()
                    )
                    Canvas3DRemoteCommandOp.CLEAR_COLOR -> gl.clearColor(
                        reader.nextFloat(), reader.nextFloat(), reader.nextFloat(), reader.nextFloat()
                    )
                    Canvas3DRemoteCommandOp.CLEAR_DEPTH -> gl.clearDepth(reader.nextFloat())
                    Canvas3DRemoteCommandOp.CLEAR_STENCIL -> gl.clearStencil(reader.nextInt())
                    Canvas3DRemoteCommandOp.CLEAR -> {
                        val names = RemoteBinaryCodecHelpers.readStringList(reader)
                        val set = names.mapNotNull { n -> GLClearBuffer.entries.firstOrNull { it.name == n } }.toSet()
                        gl.clear(set)
                    }
                    Canvas3DRemoteCommandOp.ENABLE -> {
                        readEnumOrNull(reader, GLCapability.entries)?.let { gl.enable(it) }
                    }
                    Canvas3DRemoteCommandOp.DISABLE -> {
                        readEnumOrNull(reader, GLCapability.entries)?.let { gl.disable(it) }
                    }
                    Canvas3DRemoteCommandOp.BLEND_FUNC -> {
                        val s = readEnum(reader, GLBlendFactor.entries)
                        val d = readEnum(reader, GLBlendFactor.entries)
                        gl.blendFunc(s, d)
                    }
                    Canvas3DRemoteCommandOp.BLEND_FUNC_SEPARATE -> {
                        val sr = readEnum(reader, GLBlendFactor.entries)
                        val dr = readEnum(reader, GLBlendFactor.entries)
                        val sa = readEnum(reader, GLBlendFactor.entries)
                        val da = readEnum(reader, GLBlendFactor.entries)
                        gl.blendFuncSeparate(sr, dr, sa, da)
                    }
                    Canvas3DRemoteCommandOp.BLEND_EQUATION -> {
                        val eq = readEnum(reader, GLBlendEquation.entries)
                        gl.blendEquation(eq)
                    }
                    Canvas3DRemoteCommandOp.DEPTH_FUNC -> {
                        val f = readEnum(reader, GLCompareFunction.entries)
                        gl.depthFunc(f)
                    }
                    Canvas3DRemoteCommandOp.DEPTH_MASK -> gl.depthMask(reader.nextBoolean())
                    Canvas3DRemoteCommandOp.CULL_FACE -> {
                        val side = readEnum(reader, GLFaceSide.entries)
                        gl.cullFace(side)
                    }
                    Canvas3DRemoteCommandOp.FRONT_FACE -> {
                        val w = readEnum(reader, GLWinding.entries)
                        gl.frontFace(w)
                    }
                    Canvas3DRemoteCommandOp.CREATE_SHADER -> {
                        val id = reader.nextInt()
                        val type = readEnum(reader, ShaderType.entries)
                        val src = RemoteBinaryCodecHelpers.readUtf8(reader)
                        handles.shaders[id] = gl.createShader(type, src)
                    }
                    Canvas3DRemoteCommandOp.DELETE_SHADER -> {
                        val id = reader.nextInt()
                        handles.shaders.remove(id)?.let { gl.deleteShader(it) }
                    }
                    Canvas3DRemoteCommandOp.CREATE_PROGRAM -> {
                        val id = reader.nextInt()
                        val vsId = reader.nextInt()
                        val fsId = reader.nextInt()
                        val vs = handles.shaders[vsId]
                        val fs = handles.shaders[fsId]
                        if (vs != null && fs != null) {
                            handles.programs[id] = gl.createProgram(vs, fs)
                        }
                    }
                    Canvas3DRemoteCommandOp.USE_PROGRAM -> {
                        val id = reader.nextInt()
                        handles.activeProgramServerId = if (id < 0) null else id
                        gl.useProgram(if (id < 0) null else handles.programs[id])
                    }
                    Canvas3DRemoteCommandOp.DELETE_PROGRAM -> {
                        val id = reader.nextInt()
                        handles.programs.remove(id)?.let { gl.deleteProgram(it) }
                        handles.attribsByProgram.remove(id)
                        if (handles.activeProgramServerId == id) {
                            handles.activeProgramServerId = null
                        }
                    }
                    Canvas3DRemoteCommandOp.REGISTER_ATTRIB -> {
                        val serverLoc = reader.nextInt()
                        val progId = reader.nextInt()
                        val name = RemoteBinaryCodecHelpers.readUtf8(reader)
                        val prog = handles.programs[progId]
                        val clientLoc = prog?.let { gl.getAttribLocation(it, name) }?.takeIf { it >= 0 } ?: serverLoc
                        handles.attribsByProgram.getOrPut(progId) { linkedMapOf() }[serverLoc] = clientLoc
                        handles.fallbackAttribLocations[serverLoc] = clientLoc
                    }
                    Canvas3DRemoteCommandOp.REGISTER_UNIFORM -> {
                        val uniId = reader.nextInt()
                        val progId = reader.nextInt()
                        val name = RemoteBinaryCodecHelpers.readUtf8(reader)
                        val prog = handles.programs[progId]
                        handles.uniforms[uniId] = prog?.let { gl.getUniformLocation(it, name) }
                    }
                    Canvas3DRemoteCommandOp.UNIFORM_1I -> {
                        val u = handles.uniforms[reader.nextInt()]
                        val v0 = reader.nextInt()
                        if (u != null) gl.uniform1i(u, v0)
                    }
                    Canvas3DRemoteCommandOp.UNIFORM_1F -> {
                        val u = handles.uniforms[reader.nextInt()]
                        val v0 = reader.nextFloat()
                        if (u != null) gl.uniform1f(u, v0)
                    }
                    Canvas3DRemoteCommandOp.UNIFORM_2F -> {
                        val u = handles.uniforms[reader.nextInt()]
                        val v0 = reader.nextFloat()
                        val v1 = reader.nextFloat()
                        if (u != null) gl.uniform2f(u, v0, v1)
                    }
                    Canvas3DRemoteCommandOp.UNIFORM_3F -> {
                        val u = handles.uniforms[reader.nextInt()]
                        val v0 = reader.nextFloat()
                        val v1 = reader.nextFloat()
                        val v2 = reader.nextFloat()
                        if (u != null) gl.uniform3f(u, v0, v1, v2)
                    }
                    Canvas3DRemoteCommandOp.UNIFORM_4F -> {
                        val u = handles.uniforms[reader.nextInt()]
                        val v0 = reader.nextFloat()
                        val v1 = reader.nextFloat()
                        val v2 = reader.nextFloat()
                        val v3 = reader.nextFloat()
                        if (u != null) gl.uniform4f(u, v0, v1, v2, v3)
                    }
                    Canvas3DRemoteCommandOp.UNIFORM_MAT3 -> {
                        val u = handles.uniforms[reader.nextInt()]
                        val transpose = reader.nextBoolean()
                        val n = reader.nextInt()
                        val vals = FloatArray(n) { reader.nextFloat() }
                        if (u != null) gl.uniformMatrix3fv(u, transpose, vals)
                    }
                    Canvas3DRemoteCommandOp.UNIFORM_MAT4 -> {
                        val u = handles.uniforms[reader.nextInt()]
                        val transpose = reader.nextBoolean()
                        val n = reader.nextInt()
                        val vals = FloatArray(n) { reader.nextFloat() }
                        if (u != null) gl.uniformMatrix4fv(u, transpose, vals)
                    }
                    Canvas3DRemoteCommandOp.CREATE_BUFFER -> {
                        val id = reader.nextInt()
                        handles.buffers[id] = gl.createBuffer()
                    }
                    Canvas3DRemoteCommandOp.BIND_BUFFER -> {
                        val t = readEnum(reader, GLBufferTarget.entries)
                        val id = reader.nextInt()
                        gl.bindBuffer(t, if (id < 0) null else handles.buffers[id])
                    }
                    Canvas3DRemoteCommandOp.BUFFER_DATA_FLOAT -> {
                        val t = readEnum(reader, GLBufferTarget.entries)
                        val u = readEnum(reader, GLBufferUsage.entries)
                        val len = reader.nextInt()
                        val arr = FloatArray(len) { reader.nextFloat() }
                        gl.bufferData(t, arr, u)
                    }
                    Canvas3DRemoteCommandOp.BUFFER_DATA_INT -> {
                        val t = readEnum(reader, GLBufferTarget.entries)
                        val u = readEnum(reader, GLBufferUsage.entries)
                        val len = reader.nextInt()
                        val arr = IntArray(len) { reader.nextInt() }
                        gl.bufferData(t, arr, u)
                    }
                    Canvas3DRemoteCommandOp.BUFFER_DATA_SHORT -> {
                        val t = readEnum(reader, GLBufferTarget.entries)
                        val u = readEnum(reader, GLBufferUsage.entries)
                        val len = reader.nextInt()
                        val arr = ShortArray(len) { reader.nextShort() }
                        gl.bufferData(t, arr, u)
                    }
                    Canvas3DRemoteCommandOp.BUFFER_DATA_BYTE -> {
                        val t = readEnum(reader, GLBufferTarget.entries)
                        val u = readEnum(reader, GLBufferUsage.entries)
                        val arr = RemoteBinaryCodecHelpers.readByteArray(reader)
                        gl.bufferData(t, arr, u)
                    }
                    Canvas3DRemoteCommandOp.DELETE_BUFFER -> {
                        val id = reader.nextInt()
                        handles.buffers.remove(id)?.let { gl.deleteBuffer(it) }
                    }
                    Canvas3DRemoteCommandOp.ENABLE_VERTEX_ATTRIB ->
                        gl.enableVertexAttribArray(handles.resolveAttribLocation(reader.nextInt()))
                    Canvas3DRemoteCommandOp.DISABLE_VERTEX_ATTRIB ->
                        gl.disableVertexAttribArray(handles.resolveAttribLocation(reader.nextInt()))
                    Canvas3DRemoteCommandOp.VERTEX_ATTRIB_POINTER -> {
                        val idx = handles.resolveAttribLocation(reader.nextInt())
                        val size = reader.nextInt()
                        val dt = readEnum(reader, GLDataType.entries)
                        val norm = reader.nextBoolean()
                        val stride = reader.nextInt()
                        val offset = reader.nextInt()
                        gl.vertexAttribPointer(GLVertexAttribLayout(idx, size, dt, norm, stride, offset))
                    }
                    Canvas3DRemoteCommandOp.CREATE_TEXTURE -> {
                        val id = reader.nextInt()
                        handles.textures[id] = gl.createTexture()
                    }
                    Canvas3DRemoteCommandOp.BIND_TEXTURE -> {
                        val t = readEnum(reader, GLTextureTarget.entries)
                        val id = reader.nextInt()
                        gl.bindTexture(t, if (id < 0) null else handles.textures[id])
                    }
                    Canvas3DRemoteCommandOp.ACTIVE_TEXTURE -> gl.activeTexture(reader.nextInt())
                    Canvas3DRemoteCommandOp.TEX_IMAGE_2D -> {
                        val t = readEnum(reader, GLTextureTarget.entries)
                        val level = reader.nextInt()
                        val fmt = readEnum(reader, GLTextureFormat.entries)
                        val w = reader.nextInt()
                        val h = reader.nextInt()
                        val hasBytes = reader.nextBoolean()
                        val bytes = if (hasBytes) RemoteBinaryCodecHelpers.readByteArray(reader) else null
                        gl.texImage2D(t, level, fmt, w, h, bytes)
                    }
                    Canvas3DRemoteCommandOp.TEX_PARAMETERS -> {
                        val t = readEnum(reader, GLTextureTarget.entries)
                        val minF = readEnum(reader, GLTextureFilter.entries)
                        val magF = readEnum(reader, GLTextureFilter.entries)
                        val wrapS = readEnum(reader, GLTextureWrap.entries)
                        val wrapT = readEnum(reader, GLTextureWrap.entries)
                        gl.texParameters(t, GLTextureParameters(minF, magF, wrapS, wrapT))
                    }
                    Canvas3DRemoteCommandOp.GENERATE_MIPMAP -> {
                        val t = readEnum(reader, GLTextureTarget.entries)
                        gl.generateMipmap(t)
                    }
                    Canvas3DRemoteCommandOp.DELETE_TEXTURE -> {
                        val id = reader.nextInt()
                        handles.textures.remove(id)?.let { gl.deleteTexture(it) }
                    }
                    Canvas3DRemoteCommandOp.CREATE_FRAMEBUFFER -> {
                        val id = reader.nextInt()
                        handles.framebuffers[id] = gl.createFramebuffer()
                    }
                    Canvas3DRemoteCommandOp.BIND_FRAMEBUFFER -> {
                        val t = readEnum(reader, GLFramebufferTarget.entries)
                        val id = reader.nextInt()
                        gl.bindFramebuffer(t, if (id < 0) null else handles.framebuffers[id])
                    }
                    Canvas3DRemoteCommandOp.FRAMEBUFFER_TEXTURE_2D -> {
                        val t = readEnum(reader, GLFramebufferTarget.entries)
                        val att = readEnum(reader, GLFramebufferAttachment.entries)
                        val texTarget = readEnum(reader, GLTextureTarget.entries)
                        val texId = reader.nextInt()
                        val level = reader.nextInt()
                        handles.textures[texId]?.let { tex ->
                            gl.framebufferTexture2D(t, att, texTarget, tex, level)
                        }
                    }
                    Canvas3DRemoteCommandOp.DELETE_FRAMEBUFFER -> {
                        val id = reader.nextInt()
                        handles.framebuffers.remove(id)?.let { gl.deleteFramebuffer(it) }
                    }
                    Canvas3DRemoteCommandOp.DRAW_ARRAYS -> {
                        val mode = readEnum(reader, GLPrimitive.entries)
                        gl.drawArrays(mode, reader.nextInt(), reader.nextInt())
                    }
                    Canvas3DRemoteCommandOp.DRAW_ELEMENTS -> {
                        val mode = readEnum(reader, GLPrimitive.entries)
                        val cnt = reader.nextInt()
                        val it = readEnum(reader, GLIndexType.entries)
                        val off = reader.nextInt()
                        gl.drawElements(mode, cnt, it, off)
                    }
                    Canvas3DRemoteCommandOp.DRAW_ARRAYS_INSTANCED -> {
                        val mode = readEnum(reader, GLPrimitive.entries)
                        gl.drawArraysInstanced(mode, reader.nextInt(), reader.nextInt(), reader.nextInt())
                    }
                    Canvas3DRemoteCommandOp.DRAW_ELEMENTS_INSTANCED -> {
                        val mode = readEnum(reader, GLPrimitive.entries)
                        val cnt = reader.nextInt()
                        val it = readEnum(reader, GLIndexType.entries)
                        val off = reader.nextInt()
                        val inst = reader.nextInt()
                        gl.drawElementsInstanced(mode, cnt, it, off, inst)
                    }
                    Canvas3DRemoteCommandOp.FLUSH -> {
                        gl.flush()
                        onFlushOrFinish()
                    }
                    Canvas3DRemoteCommandOp.FINISH -> {
                        gl.finish()
                        onFlushOrFinish()
                    }
                }
            }
            return count
        }
    }
}
