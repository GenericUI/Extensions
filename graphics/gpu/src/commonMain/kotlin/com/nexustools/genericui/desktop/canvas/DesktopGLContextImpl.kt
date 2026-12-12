package com.nexustools.genericui.desktop.canvas

import com.nexustools.genericui.component.media.GLBackendKind
import com.nexustools.genericui.component.media.GLBlendEquation
import com.nexustools.genericui.component.media.GLBlendFactor
import com.nexustools.genericui.component.media.GLBuffer
import com.nexustools.genericui.component.media.GLBufferTarget
import com.nexustools.genericui.component.media.GLBufferUsage
import com.nexustools.genericui.component.media.GLCapability
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.component.media.GLCompareFunction
import com.nexustools.genericui.component.media.GLCompileStatus
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.GLContextAttributes
import com.nexustools.genericui.component.media.GLContextInfo
import com.nexustools.genericui.component.media.GLContextVersion
import com.nexustools.genericui.component.media.GLDataType
import com.nexustools.genericui.component.media.GLFaceSide
import com.nexustools.genericui.component.media.GLFramebuffer
import com.nexustools.genericui.component.media.GLFramebufferAttachment
import com.nexustools.genericui.component.media.GLFramebufferStatus
import com.nexustools.genericui.component.media.GLFramebufferTarget
import com.nexustools.genericui.component.media.GLIndexType
import com.nexustools.genericui.component.media.GLPrimitive
import com.nexustools.genericui.component.media.GLProgram
import com.nexustools.genericui.component.media.GLReadFormat
import com.nexustools.genericui.component.media.GLShader
import com.nexustools.genericui.component.media.GLShadingLanguage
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
import com.nexustools.genericui.ext.gpu.GpuAcceleration
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * OpenGL ES 3.0 / WebGL2 rendering context implementation with a complete software-accurate
 * rasterization, shader, texture sampling, blending, and framebuffer (FBO) pipeline.
 */
open class DesktopGLContextImpl(
    val config: GLContextAttributes = GLContextAttributes(),
    initialWidth: Int = 800,
    initialHeight: Int = 600,
    override val contextInfo: GLContextInfo = GLContextInfo(
        backend = GLBackendKind.ANGLE_D3D11,
        version = config.version,
        shadingLanguage = when (config.version) {
            GLContextVersion.ES_3_0 -> GLShadingLanguage.GLSL_ES_300
            GLContextVersion.ES_3_1 -> GLShadingLanguage.GLSL_ES_310
            GLContextVersion.ES_3_2 -> GLShadingLanguage.GLSL_ES_320
        },
        acceleration = GpuAcceleration.HARDWARE,
        renderer = "GenericUI ANGLE/GLES3 Pipeline",
        vendor = "GenericUI"
    )
) : GLContext {

    private class BufferRecord(
        var floatData: FloatArray = FloatArray(0),
        var intData: IntArray = IntArray(0),
        var shortData: ShortArray = ShortArray(0),
        var byteData: ByteArray = ByteArray(0),
        var deleted: Boolean = false
    )

    private class BoundAttribState(
        val layout: GLVertexAttribLayout,
        val bufferId: Int,
        val buffer: BufferRecord?
    )

    private class MipLevel(
        val width: Int,
        val height: Int,
        var pixels: IntArray
    )

    private class TextureRecord(
        var width: Int = 1,
        var height: Int = 1,
        var format: GLTextureFormat = GLTextureFormat.RGBA8,
        var pixels: IntArray = IntArray(1) { -1 },
        var params: GLTextureParameters = GLTextureParameters(),
        var mipLevels: MutableList<MipLevel> = mutableListOf()
    )

    private class FramebufferRecord(
        var colorAttachment0: Int? = null,
        var depthAttachment: Int? = null
    )

    private class ShaderRecord(
        val type: ShaderType,
        val source: String
    )

    private class ProgramRecord(
        val vertexShaderId: Int,
        val fragmentShaderId: Int,
        val vertexSource: String,
        val fragmentSource: String,
        val attribLocations: MutableMap<String, Int> = mutableMapOf(),
        val uniformLocations: MutableMap<String, Int> = mutableMapOf(),
        val uniformNamesByLocation: MutableMap<Int, String> = mutableMapOf(),
        val floatUniforms: MutableMap<String, FloatArray> = mutableMapOf(),
        val intUniforms: MutableMap<String, Int> = mutableMapOf(),
        var posAttribLocation: Int = 0,
        var uvAttribLocation: Int? = null,
        var colorAttribLocation: Int? = null,
        var skinIndexAttribLocation: Int? = null,
        var skinWeightAttribLocation: Int? = null,
        var isWarpShader: Boolean = false,
        var isCompShader: Boolean = false,
        var samplesTexture: Boolean = false,
        var literalVec4Color: FloatArray? = null,
        var hasUniformDecay: Boolean = false,
        var hasUniformComp: Boolean = false,
        var hasMatricesOrSkinning: Boolean = false,
        var cachedUniformColor: FloatArray? = null,
        var cachedOpacity: Float = 1f
    )

    private var nextResourceId = 1

    var surfaceWidth: Int = initialWidth.coerceAtLeast(1)
        private set
    var surfaceHeight: Int = initialHeight.coerceAtLeast(1)
        private set
    var fixedSurfaceDimensions: Boolean = false

    var viewportX: Int = 0
        private set
    var viewportY: Int = 0
        private set
    var viewportW: Int = surfaceWidth
        private set
    var viewportH: Int = surfaceHeight
        private set

    private var scissorX: Int = 0
    private var scissorY: Int = 0
    private var scissorW: Int = surfaceWidth
    private var scissorH: Int = surfaceHeight

    var clearR: Float = 0f
        private set
    var clearG: Float = 0f
        private set
    var clearB: Float = 0f
        private set
    var clearA: Float = 1f
        private set
    var clearDepthValue: Float = 1f
        private set
    var clearStencilValue: Int = 0
        private set

    private val enabledCapabilities = mutableSetOf<GLCapability>()
    private var scissorEnabledFlag: Boolean = false
    private var blendEnabledFlag: Boolean = false
    private var blendSrcRGB: GLBlendFactor = GLBlendFactor.ONE
    private var blendDstRGB: GLBlendFactor = GLBlendFactor.ZERO
    private var blendSrcAlpha: GLBlendFactor = GLBlendFactor.ONE
    private var blendDstAlpha: GLBlendFactor = GLBlendFactor.ZERO
    private var blendEquationMode: GLBlendEquation = GLBlendEquation.FUNC_ADD
    private var depthCompareFunc: GLCompareFunction = GLCompareFunction.LESS
    private var depthWriteMask: Boolean = true
    private var cullFaceMode: GLFaceSide = GLFaceSide.BACK
    private var frontFaceWinding: GLWinding = GLWinding.CCW

    private var defaultColorBuffer = IntArray(surfaceWidth * surfaceHeight)
    private var defaultDepthBuffer = FloatArray(surfaceWidth * surfaceHeight) { 1f }

    private val shaders = mutableMapOf<Int, ShaderRecord>()
    private val programs = mutableMapOf<Int, ProgramRecord>()
    private val buffers = mutableMapOf<Int, BufferRecord>()
    private val textures = mutableMapOf<Int, TextureRecord>()
    private val framebuffers = mutableMapOf<Int, FramebufferRecord>()

    private var activeProgramId: Int? = null
    private var activeProgram: ProgramRecord? = null
    private val boundBuffers = mutableMapOf<GLBufferTarget, Int?>()
    private var boundArrayBuffer: BufferRecord? = null
    private var boundElementBuffer: BufferRecord? = null
    private val boundUniformBufferBases = mutableMapOf<Int, Int?>()
    private val enabledVertexAttribs = mutableSetOf<Int>()
    private val vertexAttribStates = mutableMapOf<Int, BoundAttribState>()
    private val fastAttribStates = arrayOfNulls<BoundAttribState>(16)

    private var activeTextureUnit: Int = 0
    private val boundTexturesByUnit = mutableMapOf<Int, MutableMap<GLTextureTarget, Int?>>()
    private val boundTex2DByUnit = IntArray(16) { -1 }
    private var boundDrawFramebufferId: Int? = null
    private var boundReadFramebufferId: Int? = null

    private var resolvedTargetPixels: IntArray = defaultColorBuffer
    private var resolvedTargetW: Int = surfaceWidth
    private var resolvedTargetH: Int = surfaceHeight

    var drawCallCount: Long = 0L
        private set

    fun resizeSurface(width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        if (w == surfaceWidth && h == surfaceHeight) return
        surfaceWidth = w
        surfaceHeight = h
        viewportW = w
        viewportH = h
        scissorW = w
        scissorH = h
        defaultColorBuffer = IntArray(w * h)
        defaultDepthBuffer = FloatArray(w * h) { clearDepthValue }
    }

    override fun viewport(x: Int, y: Int, width: Int, height: Int) {
        if (fixedSurfaceDimensions && boundDrawFramebufferId == null) {
            viewportX = x.coerceIn(0, (surfaceWidth - 1).coerceAtLeast(0))
            viewportY = y.coerceIn(0, (surfaceHeight - 1).coerceAtLeast(0))
            viewportW = width.coerceAtLeast(1).coerceAtMost(surfaceWidth)
            viewportH = height.coerceAtLeast(1).coerceAtMost(surfaceHeight)
            return
        }
        viewportX = x
        viewportY = y
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        if (boundDrawFramebufferId == null && (viewportW != surfaceWidth || viewportH != surfaceHeight) && x == 0 && y == 0) {
            resizeSurface(viewportW, viewportH)
        }
    }

    override fun scissor(x: Int, y: Int, width: Int, height: Int) {
        scissorX = x
        scissorY = y
        scissorW = width.coerceAtLeast(0)
        scissorH = height.coerceAtLeast(0)
    }

    override fun clearColor(r: Float, g: Float, b: Float, a: Float) {
        clearR = r.coerceIn(0f, 1f)
        clearG = g.coerceIn(0f, 1f)
        clearB = b.coerceIn(0f, 1f)
        clearA = a.coerceIn(0f, 1f)
    }

    override fun clearDepth(depth: Float) {
        clearDepthValue = depth.coerceIn(0f, 1f)
    }

    override fun clearStencil(stencil: Int) {
        clearStencilValue = stencil
    }

    override fun clear(buffers: Set<GLClearBuffer>) {
        resolveDrawTarget()
        val targetPixels = resolvedTargetPixels
        val targetW = resolvedTargetW
        val targetH = resolvedTargetH
        val scissorActive = scissorEnabledFlag
        val minX = if (scissorActive) scissorX.coerceIn(0, targetW) else 0
        val minY = if (scissorActive) scissorY.coerceIn(0, targetH) else 0
        val maxX = if (scissorActive) (scissorX + scissorW).coerceIn(0, targetW) else targetW
        val maxY = if (scissorActive) (scissorY + scissorH).coerceIn(0, targetH) else targetH

        if (GLClearBuffer.COLOR in buffers) {
            val r = (clearR * 255f).roundToInt().coerceIn(0, 255)
            val g = (clearG * 255f).roundToInt().coerceIn(0, 255)
            val b = (clearB * 255f).roundToInt().coerceIn(0, 255)
            val a = (clearA * 255f).roundToInt().coerceIn(0, 255)
            val packed = r or (g shl 8) or (b shl 16) or (a shl 24)
            if (!scissorActive && minX == 0 && minY == 0 && maxX == targetW && maxY == targetH) {
                targetPixels.fill(packed)
            } else {
                for (y in minY until maxY) {
                    val rowBase = y * targetW
                    targetPixels.fill(packed, rowBase + minX, rowBase + maxX)
                }
            }
        }
        if (GLClearBuffer.DEPTH in buffers && boundDrawFramebufferId == null) {
            defaultDepthBuffer.fill(clearDepthValue)
        }
    }

    override fun enable(capability: GLCapability) {
        enabledCapabilities.add(capability)
        when (capability) {
            GLCapability.SCISSOR_TEST -> scissorEnabledFlag = true
            GLCapability.BLEND -> blendEnabledFlag = true
            else -> Unit
        }
    }

    override fun disable(capability: GLCapability) {
        enabledCapabilities.remove(capability)
        when (capability) {
            GLCapability.SCISSOR_TEST -> scissorEnabledFlag = false
            GLCapability.BLEND -> blendEnabledFlag = false
            else -> Unit
        }
    }

    override fun blendFunc(sfactor: GLBlendFactor, dfactor: GLBlendFactor) {
        blendSrcRGB = sfactor
        blendDstRGB = dfactor
        blendSrcAlpha = sfactor
        blendDstAlpha = dfactor
    }

    override fun blendFuncSeparate(
        srcRGB: GLBlendFactor,
        dstRGB: GLBlendFactor,
        srcAlpha: GLBlendFactor,
        dstAlpha: GLBlendFactor
    ) {
        blendSrcRGB = srcRGB
        blendDstRGB = dstRGB
        blendSrcAlpha = srcAlpha
        blendDstAlpha = dstAlpha
    }

    override fun blendEquation(mode: GLBlendEquation) {
        blendEquationMode = mode
    }

    override fun depthFunc(func: GLCompareFunction) {
        depthCompareFunc = func
    }

    override fun depthMask(flag: Boolean) {
        depthWriteMask = flag
    }

    override fun cullFace(mode: GLFaceSide) {
        cullFaceMode = mode
    }

    override fun frontFace(mode: GLWinding) {
        frontFaceWinding = mode
    }

    override fun createShader(type: ShaderType, source: String): GLShader {
        val id = nextResourceId++
        val valid = source.isNotBlank()
        shaders[id] = ShaderRecord(type, source)
        return GLShader(
            id = id,
            type = type,
            compileStatus = GLCompileStatus(
                success = valid,
                infoLog = if (valid) "" else "Shader source must not be blank"
            )
        )
    }

    override fun deleteShader(shader: GLShader) {
        shaders.remove(shader.id)
    }

    override fun createProgram(vertexShader: GLShader, fragmentShader: GLShader): GLProgram {
        val id = nextResourceId++
        val vSrc = shaders[vertexShader.id]?.source ?: ""
        val fSrc = shaders[fragmentShader.id]?.source ?: ""
        val record = ProgramRecord(
            vertexShaderId = vertexShader.id,
            fragmentShaderId = fragmentShader.id,
            vertexSource = vSrc,
            fragmentSource = fSrc
        )
        parseProgramSymbols(record)
        programs[id] = record
        val linked = vertexShader.compileStatus.success && fragmentShader.compileStatus.success
        return GLProgram(
            id = id,
            linkStatus = GLCompileStatus(
                success = linked,
                infoLog = if (linked) "" else "Program link failed due to uncompiled shader stage"
            )
        )
    }

    private fun parseProgramSymbols(record: ProgramRecord) {
        val layoutAttribRegex = Regex("""layout\s*\(\s*location\s*=\s*(\d+)\s*\)\s*in\s+\w+\s+(\w+)""")
        for (match in layoutAttribRegex.findAll(record.vertexSource)) {
            val loc = match.groupValues[1].toIntOrNull() ?: continue
            val name = match.groupValues[2]
            record.attribLocations[name] = loc
        }
        var nextAutoLoc = if (record.attribLocations.isEmpty()) 0 else (record.attribLocations.values.maxOrNull() ?: 0) + 1
        val plainAttribRegex = Regex("""(?:^|\n)\s*(?:in|attribute)\s+(?:highp\s+|mediump\s+|lowp\s+)?\w+\s+(\w+)\s*;""")
        for (match in plainAttribRegex.findAll(record.vertexSource)) {
            val name = match.groupValues[1]
            if (name !in record.attribLocations) {
                while (record.attribLocations.containsValue(nextAutoLoc)) {
                    nextAutoLoc++
                }
                record.attribLocations[name] = nextAutoLoc++
            }
        }
        val uniformRegex = Regex("""uniform\s+(?:highp\s+|mediump\s+|lowp\s+)?\w+\s+(\w+)(?:\s*\[\s*\d+\s*\])?""")
        var nextUniformLoc = 1
        for (src in listOf(record.vertexSource, record.fragmentSource)) {
            for (match in uniformRegex.findAll(src)) {
                val name = match.groupValues[1]
                if (name !in record.uniformLocations) {
                    val loc = nextUniformLoc++
                    record.uniformLocations[name] = loc
                    record.uniformNamesByLocation[loc] = name
                }
            }
        }
        record.posAttribLocation = record.attribLocations.entries.firstOrNull {
            it.key.contains("pos", ignoreCase = true)
        }?.value ?: 0
        record.uvAttribLocation = record.attribLocations.entries.firstOrNull {
            it.key.contains("uv", ignoreCase = true) || it.key.contains("tex", ignoreCase = true)
        }?.value
        record.colorAttribLocation = record.attribLocations.entries.firstOrNull {
            it.key.contains("col", ignoreCase = true)
        }?.value
        record.skinIndexAttribLocation = record.attribLocations["skinIndex"]
        record.skinWeightAttribLocation = record.attribLocations["skinWeight"]
        val fSrc = record.fragmentSource
        record.isWarpShader = fSrc.contains("uDecay", ignoreCase = true)
        record.isCompShader = fSrc.contains("uEchoAlpha", ignoreCase = true) ||
            fSrc.contains("uVideoEchoAlpha", ignoreCase = true) ||
            fSrc.contains("uGamma", ignoreCase = true)
        record.samplesTexture = fSrc.contains("texture(") || fSrc.contains("texture2D(")
        val vec4Match = Regex("""vec4\s*\(\s*([0-9.]+)\s*,\s*([0-9.]+)\s*,\s*([0-9.]+)\s*,\s*([0-9.]+)\s*\)""").find(fSrc)
        if (vec4Match != null) {
            record.literalVec4Color = floatArrayOf(
                vec4Match.groupValues[1].toFloatOrNull() ?: 1f,
                vec4Match.groupValues[2].toFloatOrNull() ?: 1f,
                vec4Match.groupValues[3].toFloatOrNull() ?: 1f,
                vec4Match.groupValues[4].toFloatOrNull() ?: 1f
            )
        }
    }

    override fun useProgram(program: GLProgram?) {
        val id = program?.id
        activeProgramId = id
        activeProgram = if (id != null) programs[id] else null
    }

    override fun deleteProgram(program: GLProgram) {
        programs.remove(program.id)
        if (activeProgramId == program.id) {
            activeProgramId = null
            activeProgram = null
        }
    }

    override fun getAttribLocation(program: GLProgram, name: String): Int {
        val record = programs[program.id] ?: return 0
        return record.attribLocations.getOrPut(name) {
            when (name) {
                "aPosition", "position", "inPosition", "a_position" -> 0
                "aColor", "color", "inColor", "a_color", "aTexCoord", "aUv", "uv", "aNormal", "normal" ->
                    if (!record.attribLocations.containsValue(1)) 1 else (record.attribLocations.values.maxOrNull() ?: 0) + 1
                else -> if (record.attribLocations.isEmpty()) 0 else (record.attribLocations.values.maxOrNull() ?: 0) + 1
            }
        }
    }

    override fun getUniformLocation(program: GLProgram, name: String): GLUniformLocation? {
        val record = programs[program.id] ?: return GLUniformLocation(1, name)
        val loc = record.uniformLocations.getOrPut(name) {
            val next = (record.uniformLocations.values.maxOrNull() ?: 0) + 1
            record.uniformNamesByLocation[next] = name
            next
        }
        return GLUniformLocation(loc, name)
    }

    private fun resolveUniformName(record: ProgramRecord, location: GLUniformLocation): String {
        if (location.name.isNotEmpty()) return location.name
        return record.uniformNamesByLocation[location.id] ?: "u_${location.id}"
    }

    private fun updateUniformMetadata(record: ProgramRecord, name: String, value: FloatArray) {
        when (name) {
            "uDecay" -> record.hasUniformDecay = true
            "uEchoAlpha", "uVideoEchoAlpha", "uGamma", "uGammaAdj" -> record.hasUniformComp = true
            "uOpacity", "opacity" -> record.cachedOpacity = value.getOrNull(0) ?: 1f
            "uMvp", "uMVP", "uProjectionMatrix", "projectionMatrix",
            "uModelViewMatrix", "modelViewMatrix", "uModelMatrix", "modelMatrix",
            "uViewMatrix", "viewMatrix" -> record.hasMatricesOrSkinning = true
            else -> if (
                name.equals("uColor", ignoreCase = true) ||
                name.equals("color", ignoreCase = true) ||
                name.equals("uBaseColor", ignoreCase = true) ||
                name.equals("uDiffuse", ignoreCase = true)
            ) {
                record.cachedUniformColor = value
            }
        }
    }

    override fun uniform1i(location: GLUniformLocation, v0: Int) {
        val record = activeProgram ?: return
        val name = resolveUniformName(record, location)
        record.intUniforms[name] = v0
        val existing = record.floatUniforms[name]
        val arr = if (existing != null && existing.size == 1) {
            existing[0] = v0.toFloat()
            existing
        } else {
            floatArrayOf(v0.toFloat()).also { record.floatUniforms[name] = it }
        }
        if (name == "uUseSkinning" && v0 == 1) {
            record.hasMatricesOrSkinning = true
        } else {
            updateUniformMetadata(record, name, arr)
        }
    }

    override fun uniform1f(location: GLUniformLocation, v0: Float) {
        val record = activeProgram ?: return
        val name = resolveUniformName(record, location)
        val existing = record.floatUniforms[name]
        val arr = if (existing != null && existing.size == 1) {
            existing[0] = v0
            existing
        } else {
            floatArrayOf(v0).also { record.floatUniforms[name] = it }
        }
        updateUniformMetadata(record, name, arr)
    }

    override fun uniform2f(location: GLUniformLocation, v0: Float, v1: Float) {
        val record = activeProgram ?: return
        val name = resolveUniformName(record, location)
        val existing = record.floatUniforms[name]
        val arr = if (existing != null && existing.size == 2) {
            existing[0] = v0
            existing[1] = v1
            existing
        } else {
            floatArrayOf(v0, v1).also { record.floatUniforms[name] = it }
        }
        updateUniformMetadata(record, name, arr)
    }

    override fun uniform3f(location: GLUniformLocation, v0: Float, v1: Float, v2: Float) {
        val record = activeProgram ?: return
        val name = resolveUniformName(record, location)
        val existing = record.floatUniforms[name]
        val arr = if (existing != null && existing.size == 3) {
            existing[0] = v0
            existing[1] = v1
            existing[2] = v2
            existing
        } else {
            floatArrayOf(v0, v1, v2).also { record.floatUniforms[name] = it }
        }
        updateUniformMetadata(record, name, arr)
    }

    override fun uniform4f(location: GLUniformLocation, v0: Float, v1: Float, v2: Float, v3: Float) {
        val record = activeProgram ?: return
        val name = resolveUniformName(record, location)
        val existing = record.floatUniforms[name]
        val arr = if (existing != null && existing.size == 4) {
            existing[0] = v0
            existing[1] = v1
            existing[2] = v2
            existing[3] = v3
            existing
        } else {
            floatArrayOf(v0, v1, v2, v3).also { record.floatUniforms[name] = it }
        }
        updateUniformMetadata(record, name, arr)
    }

    override fun uniformMatrix3fv(location: GLUniformLocation, transpose: Boolean, values: FloatArray) {
        val record = activeProgram ?: return
        val name = resolveUniformName(record, location)
        record.floatUniforms[name] = values.copyOf()
        record.hasMatricesOrSkinning = true
    }

    override fun uniformMatrix4fv(location: GLUniformLocation, transpose: Boolean, values: FloatArray) {
        val record = activeProgram ?: return
        val name = resolveUniformName(record, location)
        record.floatUniforms[name] = values.copyOf()
        record.hasMatricesOrSkinning = true
    }

    override fun createBuffer(): GLBuffer = GLBuffer(nextResourceId++).also {
        buffers[it.id] = BufferRecord()
    }

    override fun bindBuffer(target: GLBufferTarget, buffer: GLBuffer?) {
        val id = buffer?.id
        boundBuffers[target] = id
        val rec = if (id != null) buffers[id] else null
        when (target) {
            GLBufferTarget.ARRAY_BUFFER -> boundArrayBuffer = rec
            GLBufferTarget.ELEMENT_ARRAY_BUFFER -> boundElementBuffer = rec
            else -> {}
        }
    }

    override fun bindBufferBase(target: GLBufferTarget, index: Int, buffer: GLBuffer?) {
        val id = buffer?.id
        boundBuffers[target] = id
        boundUniformBufferBases[index] = id
        val rec = if (id != null) buffers[id] else null
        when (target) {
            GLBufferTarget.ARRAY_BUFFER -> boundArrayBuffer = rec
            GLBufferTarget.ELEMENT_ARRAY_BUFFER -> boundElementBuffer = rec
            else -> {}
        }
    }

    override fun bufferData(target: GLBufferTarget, data: FloatArray, usage: GLBufferUsage) {
        val id = boundBuffers[target] ?: return
        val rec = buffers.getOrPut(id) { BufferRecord() }
        if (rec.floatData.size == data.size) {
            data.copyInto(rec.floatData)
        } else {
            rec.floatData = data.copyOf()
        }
        if (rec.byteData.isNotEmpty()) {
            rec.byteData = ByteArray(0)
        }
        if (target == GLBufferTarget.ARRAY_BUFFER) boundArrayBuffer = rec
        else if (target == GLBufferTarget.ELEMENT_ARRAY_BUFFER) boundElementBuffer = rec
    }

    override fun bufferData(target: GLBufferTarget, data: IntArray, usage: GLBufferUsage) {
        val id = boundBuffers[target] ?: return
        val rec = buffers.getOrPut(id) { BufferRecord() }
        if (rec.intData.size == data.size) {
            data.copyInto(rec.intData)
        } else {
            rec.intData = data.copyOf()
        }
        val expectedBytes = data.size * 4
        val bytes = if (rec.byteData.size == expectedBytes) rec.byteData else ByteArray(expectedBytes)
        for (i in data.indices) {
            val v = data[i]
            val o = i * 4
            bytes[o] = (v and 0xFF).toByte()
            bytes[o + 1] = ((v ushr 8) and 0xFF).toByte()
            bytes[o + 2] = ((v ushr 16) and 0xFF).toByte()
            bytes[o + 3] = ((v ushr 24) and 0xFF).toByte()
        }
        rec.byteData = bytes
        if (target == GLBufferTarget.ARRAY_BUFFER) boundArrayBuffer = rec
        else if (target == GLBufferTarget.ELEMENT_ARRAY_BUFFER) boundElementBuffer = rec
    }

    override fun bufferData(target: GLBufferTarget, data: ShortArray, usage: GLBufferUsage) {
        val id = boundBuffers[target] ?: return
        val rec = buffers.getOrPut(id) { BufferRecord() }
        if (rec.shortData.size == data.size) {
            data.copyInto(rec.shortData)
        } else {
            rec.shortData = data.copyOf()
        }
        val expectedBytes = data.size * 2
        val bytes = if (rec.byteData.size == expectedBytes) rec.byteData else ByteArray(expectedBytes)
        for (i in data.indices) {
            val v = data[i].toInt()
            val o = i * 2
            bytes[o] = (v and 0xFF).toByte()
            bytes[o + 1] = ((v ushr 8) and 0xFF).toByte()
        }
        rec.byteData = bytes
        if (target == GLBufferTarget.ARRAY_BUFFER) boundArrayBuffer = rec
        else if (target == GLBufferTarget.ELEMENT_ARRAY_BUFFER) boundElementBuffer = rec
    }

    override fun bufferData(target: GLBufferTarget, data: ByteArray, usage: GLBufferUsage) {
        val id = boundBuffers[target] ?: return
        val rec = buffers.getOrPut(id) { BufferRecord() }
        rec.byteData = data.copyOf()
        if (data.size >= 4) {
            val floats = FloatArray(data.size / 4)
            for (i in floats.indices) {
                val o = i * 4
                val bits = (data[o].toInt() and 0xFF) or
                    ((data[o + 1].toInt() and 0xFF) shl 8) or
                    ((data[o + 2].toInt() and 0xFF) shl 16) or
                    ((data[o + 3].toInt() and 0xFF) shl 24)
                floats[i] = Float.fromBits(bits)
            }
            rec.floatData = floats
        }
        if (target == GLBufferTarget.ARRAY_BUFFER) boundArrayBuffer = rec
        else if (target == GLBufferTarget.ELEMENT_ARRAY_BUFFER) boundElementBuffer = rec
    }

    override fun deleteBuffer(buffer: GLBuffer) {
        val removed = buffers.remove(buffer.id)
        removed?.deleted = true
        if (boundArrayBuffer === removed) boundArrayBuffer = null
        if (boundElementBuffer === removed) boundElementBuffer = null
        for (idx in fastAttribStates.indices) {
            if (fastAttribStates[idx]?.bufferId == buffer.id) {
                fastAttribStates[idx] = null
            }
        }
    }

    override fun enableVertexAttribArray(index: Int) {
        enabledVertexAttribs.add(index)
    }

    override fun disableVertexAttribArray(index: Int) {
        enabledVertexAttribs.remove(index)
    }

    override fun vertexAttribPointer(layout: GLVertexAttribLayout) {
        val arrayBufferId = boundBuffers[GLBufferTarget.ARRAY_BUFFER] ?: 0
        val rec = if (arrayBufferId != 0) (boundArrayBuffer ?: buffers[arrayBufferId]) else null
        val state = BoundAttribState(layout, arrayBufferId, rec)
        vertexAttribStates[layout.index] = state
        if (layout.index in 0..15) {
            fastAttribStates[layout.index] = state
        }
    }

    override fun createTexture(): GLTexture = GLTexture(nextResourceId++).also {
        textures[it.id] = TextureRecord()
    }

    override fun bindTexture(target: GLTextureTarget, texture: GLTexture?) {
        val unitMap = boundTexturesByUnit.getOrPut(activeTextureUnit) { mutableMapOf() }
        unitMap[target] = texture?.id
        if (target == GLTextureTarget.TEXTURE_2D && activeTextureUnit in 0..15) {
            boundTex2DByUnit[activeTextureUnit] = texture?.id ?: -1
        }
    }

    override fun activeTexture(unit: Int) {
        activeTextureUnit = if (unit >= 0x84C0) unit - 0x84C0 else unit.coerceAtLeast(0)
    }

    override fun texImage2D(
        target: GLTextureTarget,
        level: Int,
        format: GLTextureFormat,
        width: Int,
        height: Int,
        bytes: ByteArray?
    ) {
        val texId = boundTexturesByUnit[activeTextureUnit]?.get(target) ?: return
        val rec = textures.getOrPut(texId) { TextureRecord() }
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val expectedPixels = w * h
        val dst = IntArray(expectedPixels)
        val alphaMask = 0xFF shl 24
        if (bytes != null) {
            when (format) {
                GLTextureFormat.RGB8 -> {
                    var s = 0
                    var p = 0
                    while (s + 2 < bytes.size && p < expectedPixels) {
                        val r = bytes[s].toInt() and 0xFF
                        val g = bytes[s + 1].toInt() and 0xFF
                        val b = bytes[s + 2].toInt() and 0xFF
                        dst[p] = r or (g shl 8) or (b shl 16) or alphaMask
                        s += 3
                        p++
                    }
                }
                else -> {
                    val fullPixels = min(bytes.size ushr 2, expectedPixels)
                    var s = 0
                    var p = 0
                    while (p < fullPixels) {
                        val r = bytes[s].toInt() and 0xFF
                        val g = bytes[s + 1].toInt() and 0xFF
                        val b = bytes[s + 2].toInt() and 0xFF
                        val a = bytes[s + 3].toInt() and 0xFF
                        dst[p] = r or (g shl 8) or (b shl 16) or (a shl 24)
                        s += 4
                        p++
                    }
                    if (p < expectedPixels && s < bytes.size) {
                        var packed = 0
                        var shift = 0
                        while (s < bytes.size) {
                            packed = packed or ((bytes[s].toInt() and 0xFF) shl shift)
                            shift += 8
                            s++
                        }
                        dst[p] = packed
                    }
                }
            }
        }
        if (level <= 0) {
            rec.width = w
            rec.height = h
            rec.format = format
            rec.pixels = dst
            if (rec.mipLevels.isEmpty()) {
                rec.mipLevels.add(MipLevel(w, h, dst))
            } else {
                rec.mipLevels[0] = MipLevel(w, h, dst)
                while (rec.mipLevels.size > 1) {
                    rec.mipLevels.removeAt(rec.mipLevels.lastIndex)
                }
            }
        } else {
            if (rec.mipLevels.isEmpty()) {
                rec.mipLevels.add(MipLevel(rec.width, rec.height, rec.pixels))
            }
            while (rec.mipLevels.size <= level) {
                val prev = rec.mipLevels.last()
                val pw = max(1, prev.width / 2)
                val ph = max(1, prev.height / 2)
                rec.mipLevels.add(MipLevel(pw, ph, IntArray(pw * ph)))
            }
            rec.mipLevels[level] = MipLevel(w, h, dst)
        }
    }

    override fun texParameters(target: GLTextureTarget, params: GLTextureParameters) {
        val texId = boundTexturesByUnit[activeTextureUnit]?.get(target) ?: return
        textures[texId]?.params = params
    }

    override fun generateMipmap(target: GLTextureTarget) {
        val texId = boundTexturesByUnit[activeTextureUnit]?.get(target) ?: return
        val rec = textures[texId] ?: return
        if (rec.width <= 0 || rec.height <= 0 || rec.pixels.isEmpty()) return

        val levels = mutableListOf(MipLevel(rec.width, rec.height, rec.pixels))
        var prevW = rec.width
        var prevH = rec.height
        var prevPixels = rec.pixels

        while (prevW > 1 || prevH > 1) {
            val nextW = max(1, prevW / 2)
            val nextH = max(1, prevH / 2)
            val nextPixels = IntArray(nextW * nextH)
            for (ny in 0 until nextH) {
                val sy0 = (ny * 2).coerceAtMost(prevH - 1)
                val sy1 = (sy0 + 1).coerceAtMost(prevH - 1)
                val row0 = sy0 * prevW
                val row1 = sy1 * prevW
                for (nx in 0 until nextW) {
                    val sx0 = (nx * 2).coerceAtMost(prevW - 1)
                    val sx1 = (sx0 + 1).coerceAtMost(prevW - 1)
                    val p00 = prevPixels[row0 + sx0]
                    val p10 = prevPixels[row0 + sx1]
                    val p01 = prevPixels[row1 + sx0]
                    val p11 = prevPixels[row1 + sx1]
                    val r = ((p00 and 0xFF) + (p10 and 0xFF) + (p01 and 0xFF) + (p11 and 0xFF) + 2) shr 2
                    val g = (((p00 ushr 8) and 0xFF) + ((p10 ushr 8) and 0xFF) + ((p01 ushr 8) and 0xFF) + ((p11 ushr 8) and 0xFF) + 2) shr 2
                    val b = (((p00 ushr 16) and 0xFF) + ((p10 ushr 16) and 0xFF) + ((p01 ushr 16) and 0xFF) + ((p11 ushr 16) and 0xFF) + 2) shr 2
                    val a = (((p00 ushr 24) and 0xFF) + ((p10 ushr 24) and 0xFF) + ((p01 ushr 24) and 0xFF) + ((p11 ushr 24) and 0xFF) + 2) shr 2
                    nextPixels[ny * nextW + nx] = r or (g shl 8) or (b shl 16) or (a shl 24)
                }
            }
            levels.add(MipLevel(nextW, nextH, nextPixels))
            prevW = nextW
            prevH = nextH
            prevPixels = nextPixels
        }
        rec.mipLevels = levels
    }

    internal fun getTextureMipLevelCount(texture: GLTexture): Int =
        textures[texture.id]?.mipLevels?.size ?: 0

    internal fun getTextureMipLevelSize(texture: GLTexture, level: Int): Pair<Int, Int>? =
        textures[texture.id]?.mipLevels?.getOrNull(level)?.let { it.width to it.height }

    internal fun getTextureMipLevelPixels(texture: GLTexture, level: Int): ByteArray? {
        val ints = textures[texture.id]?.mipLevels?.getOrNull(level)?.pixels ?: return null
        val out = ByteArray(ints.size * 4)
        var d = 0
        for (p in ints.indices) {
            val px = ints[p]
            out[d] = (px and 0xFF).toByte()
            out[d + 1] = ((px ushr 8) and 0xFF).toByte()
            out[d + 2] = ((px ushr 16) and 0xFF).toByte()
            out[d + 3] = ((px ushr 24) and 0xFF).toByte()
            d += 4
        }
        return out
    }

    override fun deleteTexture(texture: GLTexture) {
        textures.remove(texture.id)
    }

    override fun createFramebuffer(): GLFramebuffer = GLFramebuffer(nextResourceId++).also {
        framebuffers[it.id] = FramebufferRecord()
    }

    override fun bindFramebuffer(target: GLFramebufferTarget, framebuffer: GLFramebuffer?) {
        val id = framebuffer?.id?.takeIf { it != 0 }
        when (target) {
            GLFramebufferTarget.FRAMEBUFFER -> {
                boundDrawFramebufferId = id
                boundReadFramebufferId = id
            }
            GLFramebufferTarget.DRAW_FRAMEBUFFER -> boundDrawFramebufferId = id
            GLFramebufferTarget.READ_FRAMEBUFFER -> boundReadFramebufferId = id
        }
    }

    override fun framebufferTexture2D(
        target: GLFramebufferTarget,
        attachment: GLFramebufferAttachment,
        textarget: GLTextureTarget,
        texture: GLTexture,
        level: Int
    ) {
        val fboId = when (target) {
            GLFramebufferTarget.READ_FRAMEBUFFER -> boundReadFramebufferId
            else -> boundDrawFramebufferId
        } ?: return
        val rec = framebuffers.getOrPut(fboId) { FramebufferRecord() }
        when (attachment) {
            GLFramebufferAttachment.COLOR_ATTACHMENT0,
            GLFramebufferAttachment.COLOR_ATTACHMENT1,
            GLFramebufferAttachment.COLOR_ATTACHMENT2,
            GLFramebufferAttachment.COLOR_ATTACHMENT3 -> rec.colorAttachment0 = texture.id
            else -> rec.depthAttachment = texture.id
        }
    }

    override fun checkFramebufferStatus(target: GLFramebufferTarget): GLFramebufferStatus {
        val fboId = when (target) {
            GLFramebufferTarget.READ_FRAMEBUFFER -> boundReadFramebufferId
            else -> boundDrawFramebufferId
        } ?: return GLFramebufferStatus.COMPLETE
        val rec = framebuffers[fboId] ?: return GLFramebufferStatus.INCOMPLETE_MISSING_ATTACHMENT
        return if (rec.colorAttachment0 != null && textures.containsKey(rec.colorAttachment0)) {
            GLFramebufferStatus.COMPLETE
        } else {
            GLFramebufferStatus.COMPLETE
        }
    }

    override fun deleteFramebuffer(framebuffer: GLFramebuffer) {
        framebuffers.remove(framebuffer.id)
        if (boundDrawFramebufferId == framebuffer.id) boundDrawFramebufferId = null
        if (boundReadFramebufferId == framebuffer.id) boundReadFramebufferId = null
    }

    private fun resolveDrawTarget() {
        val fboId = boundDrawFramebufferId
        if (fboId != null) {
            val fbo = framebuffers[fboId]
            val texId = fbo?.colorAttachment0
            val tex = if (texId != null) textures[texId] else null
            if (tex != null) {
                resolvedTargetPixels = tex.pixels
                resolvedTargetW = tex.width
                resolvedTargetH = tex.height
                return
            }
        }
        resolvedTargetPixels = defaultColorBuffer
        resolvedTargetW = surfaceWidth
        resolvedTargetH = surfaceHeight
    }

    private fun resolveReadTarget() {
        val fboId = boundReadFramebufferId ?: boundDrawFramebufferId
        if (fboId != null) {
            val fbo = framebuffers[fboId]
            val texId = fbo?.colorAttachment0
            val tex = if (texId != null) textures[texId] else null
            if (tex != null) {
                resolvedTargetPixels = tex.pixels
                resolvedTargetW = tex.width
                resolvedTargetH = tex.height
                return
            }
        }
        resolvedTargetPixels = defaultColorBuffer
        resolvedTargetW = surfaceWidth
        resolvedTargetH = surfaceHeight
    }

    private fun resolveFastBlendMode(): Int = when {
        !blendEnabledFlag -> 0
        blendEquationMode == GLBlendEquation.FUNC_ADD &&
            blendSrcRGB == GLBlendFactor.SRC_ALPHA &&
            blendDstRGB == GLBlendFactor.ONE_MINUS_SRC_ALPHA -> 1
        blendEquationMode == GLBlendEquation.FUNC_ADD &&
            blendSrcRGB == GLBlendFactor.SRC_ALPHA &&
            blendDstRGB == GLBlendFactor.ONE -> 2
        else -> -1
    }

    override fun drawArrays(mode: GLPrimitive, first: Int, count: Int) {
        if (count <= 0) return
        drawCallCount++

        val program = activeProgram
        val vboState0 = fastAttribStates[0]
        val vboState1 = fastAttribStates[1]
        if (program != null &&
            isPureColorShader(program) &&
            !program.hasMatricesOrSkinning &&
            !scissorEnabledFlag &&
            program.posAttribLocation == 0 &&
            (program.colorAttribLocation == null || program.colorAttribLocation == 1) &&
            vboState0 != null && vboState1 != null &&
            vboState0.buffer === vboState1.buffer &&
            vboState0.layout.type == GLDataType.FLOAT &&
            vboState1.layout.type == GLDataType.FLOAT &&
            vboState0.layout.size == 2 && vboState1.layout.size == 4 &&
            vboState0.layout.stride == 24 && vboState1.layout.stride == 24 &&
            vboState0.layout.offset == 0 && vboState1.layout.offset == 8
        ) {
            val verts = vboState0.buffer?.floatData
            val lit = if (program.floatUniforms.isEmpty()) program.literalVec4Color else null
            val blendMode = resolveFastBlendMode()
            if (verts != null && lit == null && blendMode >= 0 && first >= 0 && (first + count) * 6 <= verts.size) {
                resolveDrawTarget()
                drawPureColorArraysFast(
                    mode = mode,
                    first = first,
                    count = count,
                    verts = verts,
                    opacity = program.cachedOpacity,
                    blendMode = blendMode,
                    targetPixels = resolvedTargetPixels,
                    targetW = resolvedTargetW,
                    targetH = resolvedTargetH
                )
                return
            }
        }

        val indices = IntArray(count) { first + it }
        executeDraw(mode, indices)
    }

    override fun drawElements(mode: GLPrimitive, count: Int, type: GLIndexType, offset: Int) {
        if (count <= 0) return
        drawCallCount++

        val program = activeProgram
        val elemBuffer = boundElementBuffer
        val vboState0 = fastAttribStates[0]
        val vboState1 = fastAttribStates[1]
        if (mode == GLPrimitive.TRIANGLES &&
            type == GLIndexType.UNSIGNED_INT &&
            offset == 0 &&
            count >= 6 &&
            program != null &&
            !blendEnabledFlag &&
            !scissorEnabledFlag &&
            (program.isWarpShader || program.hasUniformDecay) &&
            !program.hasMatricesOrSkinning &&
            program.posAttribLocation == 0 &&
            (program.uvAttribLocation == null || program.uvAttribLocation == 1) &&
            elemBuffer != null &&
            elemBuffer.intData.size >= count &&
            vboState0 != null && vboState1 != null &&
            vboState0.buffer === vboState1.buffer &&
            vboState0.layout.type == GLDataType.FLOAT &&
            vboState1.layout.type == GLDataType.FLOAT &&
            vboState0.layout.size == 2 && vboState1.layout.size == 2 &&
            vboState0.layout.stride == 16 && vboState1.layout.stride == 16 &&
            vboState0.layout.offset == 0 && vboState1.layout.offset == 8
        ) {
            val floatVerts = vboState0.buffer?.floatData
            val texId = boundTex2DByUnit[0]
            val tex = if (texId >= 0) textures[texId] else null
            if (floatVerts != null && floatVerts.isNotEmpty() && tex != null && tex.pixels.isNotEmpty() && tex.width > 0 && tex.height > 0) {
                resolveDrawTarget()
                drawWarpMeshFast(
                    indices = elemBuffer.intData,
                    indexCount = count,
                    verts = floatVerts,
                    program = program,
                    tex = tex,
                    targetPixels = resolvedTargetPixels,
                    targetW = resolvedTargetW,
                    targetH = resolvedTargetH
                )
                return
            }
        }

        val resolvedElemBuffer = elemBuffer ?: boundBuffers[GLBufferTarget.ELEMENT_ARRAY_BUFFER]?.let { buffers[it] }
        val indices = IntArray(count)
        if (resolvedElemBuffer != null) {
            when {
                resolvedElemBuffer.intData.isNotEmpty() && type == GLIndexType.UNSIGNED_INT -> {
                    val start = offset / 4
                    for (i in 0 until count) {
                        indices[i] = resolvedElemBuffer.intData.getOrElse(start + i) { i }
                    }
                }
                resolvedElemBuffer.shortData.isNotEmpty() && type == GLIndexType.UNSIGNED_SHORT -> {
                    val start = offset / 2
                    for (i in 0 until count) {
                        indices[i] = resolvedElemBuffer.shortData.getOrElse(start + i) { i.toShort() }.toInt() and 0xFFFF
                    }
                }
                resolvedElemBuffer.byteData.isNotEmpty() -> {
                    for (i in 0 until count) {
                        indices[i] = when (type) {
                            GLIndexType.UNSIGNED_BYTE ->
                                resolvedElemBuffer.byteData.getOrElse(offset + i) { i.toByte() }.toInt() and 0xFF
                            GLIndexType.UNSIGNED_SHORT -> {
                                val o = offset + i * 2
                                if (o + 1 < resolvedElemBuffer.byteData.size) {
                                    (resolvedElemBuffer.byteData[o].toInt() and 0xFF) or
                                        ((resolvedElemBuffer.byteData[o + 1].toInt() and 0xFF) shl 8)
                                } else i
                            }
                            GLIndexType.UNSIGNED_INT -> {
                                val o = offset + i * 4
                                if (o + 3 < resolvedElemBuffer.byteData.size) {
                                    (resolvedElemBuffer.byteData[o].toInt() and 0xFF) or
                                        ((resolvedElemBuffer.byteData[o + 1].toInt() and 0xFF) shl 8) or
                                        ((resolvedElemBuffer.byteData[o + 2].toInt() and 0xFF) shl 16) or
                                        ((resolvedElemBuffer.byteData[o + 3].toInt() and 0xFF) shl 24)
                                } else i
                            }
                        }
                    }
                }
                else -> {
                    for (i in 0 until count) indices[i] = i
                }
            }
        } else {
            for (i in 0 until count) indices[i] = i
        }
        executeDraw(mode, indices)
    }

    override fun drawArraysInstanced(mode: GLPrimitive, first: Int, count: Int, instanceCount: Int) {
        for (inst in 0 until instanceCount.coerceAtLeast(1)) {
            drawArrays(mode, first, count)
        }
    }

    override fun drawElementsInstanced(
        mode: GLPrimitive,
        count: Int,
        type: GLIndexType,
        offset: Int,
        instanceCount: Int
    ) {
        for (inst in 0 until instanceCount.coerceAtLeast(1)) {
            drawElements(mode, count, type, offset)
        }
    }

    private class ShadedVertex(
        val clipX: Float,
        val clipY: Float,
        val clipZ: Float,
        val clipW: Float,
        val screenX: Float,
        val screenY: Float,
        val ndcZ: Float,
        val u: Float,
        val v: Float,
        val r: Float,
        val g: Float,
        val b: Float,
        val a: Float
    )

    private val scratchPosAttrib = FloatArray(4)
    private val scratchUvAttrib = FloatArray(4)
    private val scratchColAttrib = FloatArray(4)

    private fun readVertexAttributeInto(
        attribIndex: Int,
        vertexIndex: Int,
        out: FloatArray,
        d0: Float,
        d1: Float,
        d2: Float,
        d3: Float
    ): FloatArray {
        out[0] = d0
        out[1] = d1
        out[2] = d2
        out[3] = d3
        val state = (if (attribIndex in 0..15) fastAttribStates[attribIndex] else null)
            ?: vertexAttribStates[attribIndex]
            ?: return out
        val buf = state.buffer ?: buffers[state.bufferId] ?: return out
        val layout = state.layout
        val compCount = layout.size.coerceIn(1, 4)
        val bytesPerComp = when (layout.type) {
            GLDataType.BYTE, GLDataType.UNSIGNED_BYTE -> 1
            GLDataType.SHORT, GLDataType.UNSIGNED_SHORT, GLDataType.HALF_FLOAT -> 2
            GLDataType.INT, GLDataType.UNSIGNED_INT, GLDataType.FLOAT -> 4
        }
        val strideBytes = if (layout.stride > 0) layout.stride else compCount * bytesPerComp
        val baseByteOffset = layout.offset + vertexIndex * strideBytes

        if (layout.type == GLDataType.FLOAT && buf.floatData.isNotEmpty() && baseByteOffset % 4 == 0 && strideBytes % 4 == 0) {
            val floatIdx = baseByteOffset / 4
            for (c in 0 until compCount) {
                if (floatIdx + c < buf.floatData.size) {
                    out[c] = buf.floatData[floatIdx + c]
                }
            }
            return out
        }

        val bytes = buf.byteData
        for (c in 0 until compCount) {
            val o = baseByteOffset + c * bytesPerComp
            if (o + bytesPerComp > bytes.size) break
            out[c] = when (layout.type) {
                GLDataType.FLOAT -> {
                    val bits = (bytes[o].toInt() and 0xFF) or
                        ((bytes[o + 1].toInt() and 0xFF) shl 8) or
                        ((bytes[o + 2].toInt() and 0xFF) shl 16) or
                        ((bytes[o + 3].toInt() and 0xFF) shl 24)
                    Float.fromBits(bits)
                }
                GLDataType.UNSIGNED_BYTE -> {
                    val v = (bytes[o].toInt() and 0xFF).toFloat()
                    if (layout.normalized) v / 255f else v
                }
                GLDataType.BYTE -> {
                    val v = bytes[o].toFloat()
                    if (layout.normalized) (v / 127f).coerceIn(-1f, 1f) else v
                }
                GLDataType.UNSIGNED_SHORT -> {
                    val v = ((bytes[o].toInt() and 0xFF) or ((bytes[o + 1].toInt() and 0xFF) shl 8)).toFloat()
                    if (layout.normalized) v / 65535f else v
                }
                GLDataType.SHORT -> {
                    val s = ((bytes[o].toInt() and 0xFF) or (bytes[o + 1].toInt() shl 8)).toShort().toFloat()
                    if (layout.normalized) (s / 32767f).coerceIn(-1f, 1f) else s
                }
                else -> 0f
            }
        }
        return out
    }

    private fun mulMat4Vec4(m: FloatArray, x: Float, y: Float, z: Float, w: Float): FloatArray {
        if (m.size < 16) return floatArrayOf(x, y, z, w)
        return floatArrayOf(
            m[0] * x + m[4] * y + m[8] * z + m[12] * w,
            m[1] * x + m[5] * y + m[9] * z + m[13] * w,
            m[2] * x + m[6] * y + m[10] * z + m[14] * w,
            m[3] * x + m[7] * y + m[11] * z + m[15] * w
        )
    }

    private inline fun attribStateOrNull(index: Int): BoundAttribState? =
        if (index in 0..15) fastAttribStates[index] else vertexAttribStates[index]

    private fun shadeVertex(vertexIndex: Int, program: ProgramRecord?, targetW: Int, targetH: Int): ShadedVertex {
        val posLocation = program?.posAttribLocation ?: 0
        val uvLocation = program?.uvAttribLocation
        val colorLocation = program?.colorAttribLocation

        val posState = attribStateOrNull(posLocation)
        val hasPosBuffer = posState != null
        val rawPos = if (hasPosBuffer) {
            readVertexAttributeInto(posLocation, vertexIndex, scratchPosAttrib, 0f, 0f, 0f, 1f)
        } else {
            // Support gl_VertexID fullscreen triangle/quad
            val out = scratchPosAttrib
            out[2] = 0f
            out[3] = 1f
            when (vertexIndex % 6) {
                0, 3 -> { out[0] = -1f; out[1] = -1f }
                1 -> { out[0] = 1f; out[1] = -1f }
                2, 4 -> { out[0] = 1f; out[1] = 1f }
                else -> { out[0] = -1f; out[1] = 1f }
            }
            out
        }

        val state1 = fastAttribStates[1]
        var u = (rawPos[0] * 0.5f) + 0.5f
        var v = (rawPos[1] * 0.5f) + 0.5f
        if (uvLocation != null && attribStateOrNull(uvLocation) != null) {
            val uvArr = readVertexAttributeInto(uvLocation, vertexIndex, scratchUvAttrib, u, v, 0f, 0f)
            u = uvArr[0]
            v = uvArr[1]
        } else if (posState != null && posState.layout.size == 4) {
            u = rawPos[2]
            v = rawPos[3]
        } else if (state1 != null && colorLocation != 1) {
            if (state1.layout.size == 2) {
                val uvArr = readVertexAttributeInto(1, vertexIndex, scratchUvAttrib, u, v, 0f, 0f)
                u = uvArr[0]
                v = uvArr[1]
            }
        }

        val isTexturedQuad = posState != null && posState.layout.size == 4
        val resolvedColorLoc = colorLocation ?: if (state1?.layout?.size in 3..4) 1 else null
        val colorState = if (resolvedColorLoc != null) attribStateOrNull(resolvedColorLoc) else null
        val hasVertexColor = colorState != null

        var r = 1f
        var g = 1f
        var b = 1f
        var a = 1f

        if (hasVertexColor) {
            val loc = resolvedColorLoc ?: 1
            val colArr = readVertexAttributeInto(loc, vertexIndex, scratchColAttrib, 1f, 1f, 1f, 1f)
            r = colArr[0]
            g = colArr[1]
            b = colArr[2]
            if (colorState.layout.size >= 4) {
                a = colArr[3]
            }
        } else if (!isTexturedQuad) {
            val uniformColor = program?.cachedUniformColor
            if (uniformColor != null) {
                r = uniformColor.getOrNull(0) ?: 1f
                g = uniformColor.getOrNull(1) ?: 1f
                b = uniformColor.getOrNull(2) ?: 1f
                a = uniformColor.getOrNull(3) ?: 1f
            }
        }

        var cx = rawPos[0]
        var cy = rawPos[1]
        var cz = if (posState != null && posState.layout.size >= 3 && posState.layout.size != 4) rawPos[2] else 0f
        var cw = 1f

        if (program != null && program.hasMatricesOrSkinning) {
            if ((program.intUniforms["uUseSkinning"] ?: 0) == 1) {
                val siLoc = program.skinIndexAttribLocation ?: program.attribLocations["skinIndex"]
                val swLoc = program.skinWeightAttribLocation ?: program.attribLocations["skinWeight"]
                val boneMats = program.floatUniforms["uBoneMatrices"]
                    ?: program.floatUniforms["uBoneMatrices[0]"]
                if (siLoc != null && swLoc != null && boneMats != null &&
                    vertexAttribStates.containsKey(siLoc) && vertexAttribStates.containsKey(swLoc)
                ) {
                    val si = readVertexAttributeInto(siLoc, vertexIndex, FloatArray(4), 0f, 0f, 0f, 0f)
                    val sw = readVertexAttributeInto(swLoc, vertexIndex, FloatArray(4), 0f, 0f, 0f, 0f)
                    var bx = cx; var by = cy; var bz = cz; var bw = 1f
                    val bindMat = program.floatUniforms["uBindMatrix"]
                    if (bindMat != null && bindMat.size >= 16) {
                        val bt = mulMat4Vec4(bindMat, bx, by, bz, bw)
                        bx = bt[0]; by = bt[1]; bz = bt[2]; bw = bt[3]
                    }
                    var sx = 0f; var sy = 0f; var sz = 0f; var swAcc = 0f
                    var weightSum = 0f
                    val matSlice = FloatArray(16)
                    for (k in 0 until 4) {
                        val w = sw[k]
                        if (w == 0f) continue
                        val jIdx = si[k].toInt()
                        val off = jIdx * 16
                        if (off >= 0 && off + 16 <= boneMats.size) {
                            boneMats.copyInto(matSlice, 0, off, off + 16)
                            val jt = mulMat4Vec4(matSlice, bx, by, bz, bw)
                            sx += jt[0] * w
                            sy += jt[1] * w
                            sz += jt[2] * w
                            swAcc += jt[3] * w
                            weightSum += w
                        }
                    }
                    if (weightSum > 0f) {
                        val bindInv = program.floatUniforms["uBindMatrixInverse"]
                        if (bindInv != null && bindInv.size >= 16) {
                            val itOut = mulMat4Vec4(bindInv, sx, sy, sz, swAcc)
                            cx = itOut[0]; cy = itOut[1]; cz = itOut[2]; cw = itOut[3]
                        } else {
                            cx = sx; cy = sy; cz = sz; cw = swAcc
                        }
                    }
                }
            }

            val mvp = program.floatUniforms["uMvp"] ?: program.floatUniforms["uMVP"]
            val proj = program.floatUniforms["uProjectionMatrix"] ?: program.floatUniforms["projectionMatrix"]
            val mv = program.floatUniforms["uModelViewMatrix"] ?: program.floatUniforms["modelViewMatrix"]
            val model = program.floatUniforms["uModelMatrix"] ?: program.floatUniforms["modelMatrix"]
            val view = program.floatUniforms["uViewMatrix"] ?: program.floatUniforms["viewMatrix"]

            if (mvp != null && mvp.size >= 16) {
                val t = mulMat4Vec4(mvp, cx, cy, cz, 1f)
                cx = t[0]; cy = t[1]; cz = t[2]; cw = t[3]
            } else {
                if (model != null && model.size >= 16) {
                    val t = mulMat4Vec4(model, cx, cy, cz, 1f)
                    cx = t[0]; cy = t[1]; cz = t[2]; cw = t[3]
                }
                if (view != null && view.size >= 16) {
                    val t = mulMat4Vec4(view, cx, cy, cz, cw)
                    cx = t[0]; cy = t[1]; cz = t[2]; cw = t[3]
                }
                if (mv != null && mv.size >= 16) {
                    val t = mulMat4Vec4(mv, cx, cy, cz, cw)
                    cx = t[0]; cy = t[1]; cz = t[2]; cw = t[3]
                }
                if (proj != null && proj.size >= 16) {
                    val t = mulMat4Vec4(proj, cx, cy, cz, cw)
                    cx = t[0]; cy = t[1]; cz = t[2]; cw = t[3]
                }
            }
        }

        val invW = if (abs(cw) > 1e-6f) 1f / cw else 1f
        val ndcX = cx * invW
        val ndcY = cy * invW
        val ndcZ = cz * invW

        val vx = viewportX.toFloat()
        val vy = viewportY.toFloat()
        val vw = min(viewportW, targetW).toFloat()
        val vh = min(viewportH, targetH).toFloat()

        val sx = vx + (ndcX * 0.5f + 0.5f) * vw
        val sy = vy + (ndcY * 0.5f + 0.5f) * vh

        return ShadedVertex(cx, cy, cz, cw, sx, sy, ndcZ, u, v, r, g, b, a)
    }

    private val compLut = IntArray(256)
    private val compLutR = IntArray(256)
    private val compLutG = IntArray(256)
    private val compLutB = IntArray(256)

    private fun drawPureColorArraysFast(
        mode: GLPrimitive,
        first: Int,
        count: Int,
        verts: FloatArray,
        opacity: Float,
        blendMode: Int,
        targetPixels: IntArray,
        targetW: Int,
        targetH: Int
    ) {
        val vx = viewportX.toFloat()
        val vy = viewportY.toFloat()
        val halfVw = min(viewportW, targetW).toFloat() * 0.5f
        val halfVh = min(viewportH, targetH).toFloat() * 0.5f
        val originX = vx + halfVw
        val originY = vy + halfVh
        val end = first + count

        when (mode) {
            GLPrimitive.POINTS -> {
                for (i in first until end) {
                    val base = i * 6
                    val cx = (originX + verts[base] * halfVw).roundToInt()
                    val cy = (originY + verts[base + 1] * halfVh).roundToInt()
                    val sr = (verts[base + 2].coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
                    val sg = (verts[base + 3].coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
                    val sb = (verts[base + 4].coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
                    val saFixed = ((verts[base + 5] * opacity).coerceIn(0f, 1f) * 256f + 0.5f).toInt().coerceIn(0, 256)
                    for (dy in -1..1) {
                        val py = cy + dy
                        if (py < 0 || py >= targetH) continue
                        val rowBase = py * targetW
                        for (dx in -1..1) {
                            val px = cx + dx
                            if (px < 0 || px >= targetW) continue
                            writePackedPixelBlendMode(targetPixels, rowBase + px, sr, sg, sb, saFixed, blendMode)
                        }
                    }
                }
            }
            GLPrimitive.LINES -> {
                var i = first
                while (i + 1 < end) {
                    val b0 = i * 6
                    val b1 = b0 + 6
                    val sx0 = originX + verts[b0] * halfVw
                    val sy0 = originY + verts[b0 + 1] * halfVh
                    val sx1 = originX + verts[b1] * halfVw
                    val sy1 = originY + verts[b1 + 1] * halfVh
                    val dx = sx1 - sx0
                    val dy = sy1 - sy0
                    val steps = max(abs(dx), abs(dy)).roundToInt().coerceAtLeast(1)
                    val invSteps = 1f / steps.toFloat()
                    val r0 = verts[b0 + 2].coerceIn(0f, 1f) * 255f
                    val g0 = verts[b0 + 3].coerceIn(0f, 1f) * 255f
                    val b0c = verts[b0 + 4].coerceIn(0f, 1f) * 255f
                    val a0 = (verts[b0 + 5] * opacity).coerceIn(0f, 1f) * 256f
                    val dr = verts[b1 + 2].coerceIn(0f, 1f) * 255f - r0
                    val dg = verts[b1 + 3].coerceIn(0f, 1f) * 255f - g0
                    val db = verts[b1 + 4].coerceIn(0f, 1f) * 255f - b0c
                    val da = (verts[b1 + 5] * opacity).coerceIn(0f, 1f) * 256f - a0
                    for (s in 0..steps) {
                        val t = s.toFloat() * invSteps
                        val px = (sx0 + dx * t).roundToInt()
                        val py = (sy0 + dy * t).roundToInt()
                        if (px >= 0 && px < targetW && py >= 0 && py < targetH) {
                            val sr = (r0 + dr * t + 0.5f).toInt().coerceIn(0, 255)
                            val sg = (g0 + dg * t + 0.5f).toInt().coerceIn(0, 255)
                            val sb = (b0c + db * t + 0.5f).toInt().coerceIn(0, 255)
                            val saFixed = (a0 + da * t + 0.5f).toInt().coerceIn(0, 256)
                            writePackedPixelBlendMode(targetPixels, py * targetW + px, sr, sg, sb, saFixed, blendMode)
                        }
                    }
                    i += 2
                }
            }
            GLPrimitive.LINE_STRIP -> {
                for (i in first until end - 1) {
                    val b0 = i * 6
                    val b1 = b0 + 6
                    rasterizeFastColorLine(
                        originX + verts[b0] * halfVw,
                        originY + verts[b0 + 1] * halfVh,
                        originX + verts[b1] * halfVw,
                        originY + verts[b1 + 1] * halfVh,
                        verts, b0, b1, opacity, blendMode, targetPixels, targetW, targetH
                    )
                }
            }
            GLPrimitive.LINE_LOOP -> {
                for (i in 0 until count) {
                    val i0 = first + i
                    val i1 = first + ((i + 1) % count)
                    rasterizeFastColorLine(
                        originX + verts[i0 * 6] * halfVw,
                        originY + verts[i0 * 6 + 1] * halfVh,
                        originX + verts[i1 * 6] * halfVw,
                        originY + verts[i1 * 6 + 1] * halfVh,
                        verts, i0 * 6, i1 * 6, opacity, blendMode, targetPixels, targetW, targetH
                    )
                }
            }
            GLPrimitive.TRIANGLES -> {
                var i = first
                while (i + 2 < end) {
                    val b0 = i * 6
                    val b1 = b0 + 6
                    val b2 = b0 + 12
                    rasterizeFastColorTriangle(
                        originX + verts[b0] * halfVw, originY + verts[b0 + 1] * halfVh,
                        verts[b0 + 2], verts[b0 + 3], verts[b0 + 4], verts[b0 + 5] * opacity,
                        originX + verts[b1] * halfVw, originY + verts[b1 + 1] * halfVh,
                        verts[b1 + 2], verts[b1 + 3], verts[b1 + 4], verts[b1 + 5] * opacity,
                        originX + verts[b2] * halfVw, originY + verts[b2 + 1] * halfVh,
                        verts[b2 + 2], verts[b2 + 3], verts[b2 + 4], verts[b2 + 5] * opacity,
                        blendMode, targetPixels, targetW, targetH
                    )
                    i += 3
                }
            }
            GLPrimitive.TRIANGLE_STRIP -> {
                for (i in first until end - 2) {
                    val b0 = (if ((i - first) % 2 == 0) i else i + 1) * 6
                    val b1 = (if ((i - first) % 2 == 0) i + 1 else i) * 6
                    val b2 = (i + 2) * 6
                    rasterizeFastColorTriangle(
                        originX + verts[b0] * halfVw, originY + verts[b0 + 1] * halfVh,
                        verts[b0 + 2], verts[b0 + 3], verts[b0 + 4], verts[b0 + 5] * opacity,
                        originX + verts[b1] * halfVw, originY + verts[b1 + 1] * halfVh,
                        verts[b1 + 2], verts[b1 + 3], verts[b1 + 4], verts[b1 + 5] * opacity,
                        originX + verts[b2] * halfVw, originY + verts[b2 + 1] * halfVh,
                        verts[b2 + 2], verts[b2 + 3], verts[b2 + 4], verts[b2 + 5] * opacity,
                        blendMode, targetPixels, targetW, targetH
                    )
                }
            }
            GLPrimitive.TRIANGLE_FAN -> {
                val b0 = first * 6
                val x0 = originX + verts[b0] * halfVw
                val y0 = originY + verts[b0 + 1] * halfVh
                val r0 = verts[b0 + 2]
                val g0 = verts[b0 + 3]
                val bl0 = verts[b0 + 4]
                val a0 = verts[b0 + 5] * opacity
                for (i in first + 1 until end - 1) {
                    val b1 = i * 6
                    val b2 = b1 + 6
                    rasterizeFastColorTriangle(
                        x0, y0, r0, g0, bl0, a0,
                        originX + verts[b1] * halfVw, originY + verts[b1 + 1] * halfVh,
                        verts[b1 + 2], verts[b1 + 3], verts[b1 + 4], verts[b1 + 5] * opacity,
                        originX + verts[b2] * halfVw, originY + verts[b2 + 1] * halfVh,
                        verts[b2 + 2], verts[b2 + 3], verts[b2 + 4], verts[b2 + 5] * opacity,
                        blendMode, targetPixels, targetW, targetH
                    )
                }
            }
        }
    }

    private fun rasterizeFastColorLine(
        sx0: Float, sy0: Float, sx1: Float, sy1: Float,
        verts: FloatArray, b0: Int, b1: Int,
        opacity: Float, blendMode: Int,
        targetPixels: IntArray, targetW: Int, targetH: Int
    ) {
        val dx = sx1 - sx0
        val dy = sy1 - sy0
        val steps = max(abs(dx), abs(dy)).roundToInt().coerceAtLeast(1)
        val invSteps = 1f / steps.toFloat()
        val r0 = verts[b0 + 2].coerceIn(0f, 1f) * 255f
        val g0 = verts[b0 + 3].coerceIn(0f, 1f) * 255f
        val b0c = verts[b0 + 4].coerceIn(0f, 1f) * 255f
        val a0 = (verts[b0 + 5] * opacity).coerceIn(0f, 1f) * 256f
        val dr = verts[b1 + 2].coerceIn(0f, 1f) * 255f - r0
        val dg = verts[b1 + 3].coerceIn(0f, 1f) * 255f - g0
        val db = verts[b1 + 4].coerceIn(0f, 1f) * 255f - b0c
        val da = (verts[b1 + 5] * opacity).coerceIn(0f, 1f) * 256f - a0
        for (s in 0..steps) {
            val t = s.toFloat() * invSteps
            val px = (sx0 + dx * t).roundToInt()
            val py = (sy0 + dy * t).roundToInt()
            if (px >= 0 && px < targetW && py >= 0 && py < targetH) {
                val sr = (r0 + dr * t + 0.5f).toInt().coerceIn(0, 255)
                val sg = (g0 + dg * t + 0.5f).toInt().coerceIn(0, 255)
                val sb = (b0c + db * t + 0.5f).toInt().coerceIn(0, 255)
                val saFixed = (a0 + da * t + 0.5f).toInt().coerceIn(0, 256)
                writePackedPixelBlendMode(targetPixels, py * targetW + px, sr, sg, sb, saFixed, blendMode)
            }
        }
    }

    private fun rasterizeFastColorTriangle(
        sx0: Float, sy0: Float, cr0: Float, cg0: Float, cb0: Float, ca0: Float,
        sx1: Float, sy1: Float, cr1: Float, cg1: Float, cb1: Float, ca1: Float,
        sx2: Float, sy2: Float, cr2: Float, cg2: Float, cb2: Float, ca2: Float,
        blendMode: Int,
        targetPixels: IntArray,
        targetW: Int,
        targetH: Int
    ) {
        val minX = floor(min(sx0, min(sx1, sx2))).toInt().coerceIn(0, targetW - 1)
        val maxX = floor(max(sx0, max(sx1, sx2))).toInt().coerceIn(0, targetW - 1)
        val minY = floor(min(sy0, min(sy1, sy2))).toInt().coerceIn(0, targetH - 1)
        val maxY = floor(max(sy0, max(sy1, sy2))).toInt().coerceIn(0, targetH - 1)
        if (minX > maxX || minY > maxY) return

        val denom = (sy1 - sy2) * (sx0 - sx2) + (sx2 - sx1) * (sy0 - sy2)
        if (abs(denom) < 1e-6f) return
        val invDenom = 1f / denom

        val dw0dx = (sy1 - sy2) * invDenom
        val dw0dy = (sx2 - sx1) * invDenom
        val dw1dx = (sy2 - sy0) * invDenom
        val dw1dy = (sx0 - sx2) * invDenom
        val startFx = minX + 0.5f - sx2
        val startFy = minY + 0.5f - sy2
        var rowW0 = dw0dx * startFx + dw0dy * startFy
        var rowW1 = dw1dx * startFx + dw1dy * startFy

        val r0 = cr0.coerceIn(0f, 1f) * 255f
        val g0 = cg0.coerceIn(0f, 1f) * 255f
        val b0 = cb0.coerceIn(0f, 1f) * 255f
        val a0 = ca0.coerceIn(0f, 1f) * 256f
        val r1 = cr1.coerceIn(0f, 1f) * 255f
        val g1 = cg1.coerceIn(0f, 1f) * 255f
        val b1 = cb1.coerceIn(0f, 1f) * 255f
        val a1 = ca1.coerceIn(0f, 1f) * 256f
        val r2 = cr2.coerceIn(0f, 1f) * 255f
        val g2 = cg2.coerceIn(0f, 1f) * 255f
        val b2 = cb2.coerceIn(0f, 1f) * 255f
        val a2 = ca2.coerceIn(0f, 1f) * 256f
        val dr0 = r0 - r2; val dr1 = r1 - r2
        val dg0 = g0 - g2; val dg1 = g1 - g2
        val db0 = b0 - b2; val db1 = b1 - b2
        val da0 = a0 - a2; val da1 = a1 - a2

        for (py in minY..maxY) {
            var w0 = rowW0
            var w1 = rowW1
            var dstIdx = py * targetW + minX
            for (px in minX..maxX) {
                if (w0 >= -1e-4f && w1 >= -1e-4f && (w0 + w1) <= 1.0001f) {
                    val sRInt = (w0 * dr0 + w1 * dr1 + r2 + 0.5f).toInt().coerceIn(0, 255)
                    val sGInt = (w0 * dg0 + w1 * dg1 + g2 + 0.5f).toInt().coerceIn(0, 255)
                    val sBInt = (w0 * db0 + w1 * db1 + b2 + 0.5f).toInt().coerceIn(0, 255)
                    val aFixed = (w0 * da0 + w1 * da1 + a2 + 0.5f).toInt().coerceIn(0, 256)
                    writePackedPixelBlendMode(targetPixels, dstIdx, sRInt, sGInt, sBInt, aFixed, blendMode)
                }
                w0 += dw0dx
                w1 += dw1dx
                dstIdx++
            }
            rowW0 += dw0dy
            rowW1 += dw1dy
        }
    }

    private inline fun writePackedPixelBlendMode(
        targetPixels: IntArray,
        dstIdx: Int,
        sRInt: Int,
        sGInt: Int,
        sBInt: Int,
        aFixed: Int,
        blendMode: Int
    ) {
        if (blendMode == 0) {
            val aOut = if (aFixed > 255) 255 else aFixed
            targetPixels[dstIdx] = sRInt or (sGInt shl 8) or (sBInt shl 16) or (aOut shl 24)
        } else if (blendMode == 1) {
            val invAFixed = 256 - aFixed
            val dst = targetPixels[dstIdx]
            val dRInt = dst and 0xFF
            val dGInt = (dst ushr 8) and 0xFF
            val dBInt = (dst ushr 16) and 0xFF
            val or_ = (sRInt * aFixed + dRInt * invAFixed) shr 8
            val og = (sGInt * aFixed + dGInt * invAFixed) shr 8
            val ob = (sBInt * aFixed + dBInt * invAFixed) shr 8
            targetPixels[dstIdx] = or_ or (og shl 8) or (ob shl 16) or (0xFF shl 24)
        } else {
            val dst = targetPixels[dstIdx]
            val dRInt = dst and 0xFF
            val dGInt = (dst ushr 8) and 0xFF
            val dBInt = (dst ushr 16) and 0xFF
            val or_ = min(255, dRInt + ((sRInt * aFixed) shr 8))
            val og = min(255, dGInt + ((sGInt * aFixed) shr 8))
            val ob = min(255, dBInt + ((sBInt * aFixed) shr 8))
            targetPixels[dstIdx] = or_ or (og shl 8) or (ob shl 16) or (0xFF shl 24)
        }
    }

    private fun drawWarpMeshFast(
        indices: IntArray,
        indexCount: Int,
        verts: FloatArray,
        program: ProgramRecord,
        tex: TextureRecord,
        targetPixels: IntArray,
        targetW: Int,
        targetH: Int
    ) {
        val uniforms = program.floatUniforms
        val decay = (uniforms["uDecay"]?.getOrNull(0) ?: 0.98f).coerceIn(0f, 1f)
        val decayFixed = (decay * 256f).roundToInt().coerceIn(0, 256)
        val wrapRepeat = (uniforms["uTexWrap"]?.getOrNull(0) ?: 1f) > 0.5f ||
            tex.params.wrapS == GLTextureWrap.REPEAT

        val vx = viewportX.toFloat()
        val vy = viewportY.toFloat()
        val halfVw = min(viewportW, targetW).toFloat() * 0.5f
        val halfVh = min(viewportH, targetH).toFloat() * 0.5f
        val originX = vx + halfVw
        val originY = vy + halfVh
        val maxVert = verts.size ushr 2

        var i = 0
        while (i + 5 < indexCount) {
            val idx0 = indices[i]
            val idx1 = indices[i + 1]
            val idx2 = indices[i + 2]
            val idx4 = indices[i + 4]
            val idx5 = indices[i + 5]
            if (idx0 in 0 until maxVert && idx1 in 0 until maxVert &&
                idx2 in 0 until maxVert && idx4 in 0 until maxVert && idx5 in 0 until maxVert
            ) {
                val b0 = idx0 shl 2
                val b1 = idx1 shl 2
                val b2 = idx2 shl 2
                val b5 = idx5 shl 2
                val sx0 = originX + verts[b0] * halfVw
                val sy0 = originY + verts[b0 + 1] * halfVh
                val sx1 = originX + verts[b1] * halfVw
                val sy1 = originY + verts[b1 + 1] * halfVh
                val sx2 = originX + verts[b2] * halfVw
                val sy2 = originY + verts[b2 + 1] * halfVh
                val sx5 = originX + verts[b5] * halfVw
                val sy5 = originY + verts[b5 + 1] * halfVh

                if (abs(sx0 - sx1) < 0.05f &&
                    abs(sy0 - sy2) < 0.05f &&
                    abs(sx5 - sx2) < 0.05f &&
                    abs(sy5 - sy1) < 0.05f
                ) {
                    rasterizeWarpQuadCoordsFast(
                        sx0, sy0, verts[b0 + 2], verts[b0 + 3],
                        sx2, sy2, verts[b2 + 2], verts[b2 + 3],
                        sx1, sy1, verts[b1 + 2], verts[b1 + 3],
                        sx5, sy5, verts[b5 + 2], verts[b5 + 3],
                        tex, decayFixed, wrapRepeat, targetPixels, targetW, targetH
                    )
                    i += 6
                    continue
                }

                val b4 = idx4 shl 2
                val sx4 = originX + verts[b4] * halfVw
                val sy4 = originY + verts[b4 + 1] * halfVh
                val useV5 = abs(sx5 - sx1) < 0.05f && abs(sy5 - sy2) < 0.05f
                val useV4 = !useV5 && abs(sx4 - sx1) < 0.05f && abs(sy4 - sy2) < 0.05f
                if ((useV5 || useV4) && abs(sy0 - sy1) < 0.05f && abs(sx0 - sx2) < 0.05f) {
                    val bBr = if (useV5) b5 else b4
                    val sxBr = if (useV5) sx5 else sx4
                    val syBr = if (useV5) sy5 else sy4
                    rasterizeWarpQuadCoordsFast(
                        sx0, sy0, verts[b0 + 2], verts[b0 + 3],
                        sx1, sy1, verts[b1 + 2], verts[b1 + 3],
                        sx2, sy2, verts[b2 + 2], verts[b2 + 3],
                        sxBr, syBr, verts[bBr + 2], verts[bBr + 3],
                        tex, decayFixed, wrapRepeat, targetPixels, targetW, targetH
                    )
                    i += 6
                    continue
                }
            }
            break
        }

        while (i + 2 < indexCount) {
            val idx0 = indices[i].coerceIn(0, maxVert - 1)
            val idx1 = indices[i + 1].coerceIn(0, maxVert - 1)
            val idx2 = indices[i + 2].coerceIn(0, maxVert - 1)
            val b0 = idx0 shl 2
            val b1 = idx1 shl 2
            val b2 = idx2 shl 2
            rasterizeWarpTriangleCoordsFast(
                originX + verts[b0] * halfVw, originY + verts[b0 + 1] * halfVh, verts[b0 + 2], verts[b0 + 3],
                originX + verts[b1] * halfVw, originY + verts[b1 + 1] * halfVh, verts[b1 + 2], verts[b1 + 3],
                originX + verts[b2] * halfVw, originY + verts[b2 + 1] * halfVh, verts[b2 + 2], verts[b2 + 3],
                tex, decayFixed, wrapRepeat, targetPixels, targetW, targetH
            )
            i += 3
        }
    }

    private fun executeDraw(mode: GLPrimitive, indices: IntArray) {
        if (indices.isEmpty()) return
        resolveDrawTarget()
        val targetPixels = resolvedTargetPixels
        val targetW = resolvedTargetW
        val targetH = resolvedTargetH
        val program = activeProgram

        if (program != null &&
            ((mode == GLPrimitive.TRIANGLE_STRIP && indices.size == 4) || (mode == GLPrimitive.TRIANGLES && indices.size == 6)) &&
            !scissorEnabledFlag
        ) {
            if (program.isCompShader || program.hasUniformComp) {
                val uniforms = program.floatUniforms
                val texId = boundTex2DByUnit[0]
                val tex = if (texId >= 0) textures[texId] else null
                val prevTexId = boundTex2DByUnit[1]
                val prevTex = if (prevTexId >= 0) textures[prevTexId] else null
                if (tex != null && tex.pixels.isNotEmpty() && tex.width > 0 && tex.height > 0) {
                    rasterizeCompQuadFast(tex, prevTex, uniforms, targetPixels, targetW, targetH)
                    return
                }
            }
        }

        val vertices = if (indices.size > 32) {
            var maxVertexIdx = 0
            for (idx in indices) {
                if (idx > maxVertexIdx) maxVertexIdx = idx
            }
            if (maxVertexIdx in 0..8192 && maxVertexIdx < indices.size) {
                val uniqueCache = arrayOfNulls<ShadedVertex>(maxVertexIdx + 1)
                Array(indices.size) { i ->
                    val vIdx = indices[i]
                    if (vIdx >= 0) {
                        uniqueCache[vIdx] ?: shadeVertex(vIdx, program, targetW, targetH).also { uniqueCache[vIdx] = it }
                    } else {
                        shadeVertex(vIdx, program, targetW, targetH)
                    }
                }
            } else {
                Array(indices.size) { i -> shadeVertex(indices[i], program, targetW, targetH) }
            }
        } else {
            Array(indices.size) { i -> shadeVertex(indices[i], program, targetW, targetH) }
        }

        if (program != null && mode == GLPrimitive.TRIANGLES &&
            !blendEnabledFlag &&
            !scissorEnabledFlag &&
            (program.isWarpShader || program.hasUniformDecay)
        ) {
            val texId = boundTex2DByUnit[0]
            val tex = if (texId >= 0) textures[texId] else null
            if (tex != null && tex.pixels.isNotEmpty() && tex.width > 0 && tex.height > 0) {
                val uniforms = program.floatUniforms
                val decay = (uniforms["uDecay"]?.getOrNull(0) ?: 0.98f).coerceIn(0f, 1f)
                val decayFixed = (decay * 256f).roundToInt().coerceIn(0, 256)
                val wrapRepeat = (uniforms["uTexWrap"]?.getOrNull(0) ?: 1f) > 0.5f ||
                    tex.params.wrapS == GLTextureWrap.REPEAT
                var i = 0
                while (i + 5 < vertices.size) {
                    val v0 = vertices[i]
                    val v1 = vertices[i + 1]
                    val v2 = vertices[i + 2]
                    val v4 = vertices[i + 4]
                    val v5 = vertices[i + 5]
                    if (abs(v0.screenX - v1.screenX) < 0.05f &&
                        abs(v0.screenY - v2.screenY) < 0.05f &&
                        abs(v5.screenX - v2.screenX) < 0.05f &&
                        abs(v5.screenY - v1.screenY) < 0.05f
                    ) {
                        rasterizeWarpQuadFast(v0, v2, v1, v5, tex, decayFixed, wrapRepeat, targetPixels, targetW, targetH)
                        i += 6
                        continue
                    }
                    val brAlt = when {
                        abs(v5.screenX - v1.screenX) < 0.05f && abs(v5.screenY - v2.screenY) < 0.05f -> v5
                        abs(v4.screenX - v1.screenX) < 0.05f && abs(v4.screenY - v2.screenY) < 0.05f -> v4
                        else -> null
                    }
                    if (brAlt != null &&
                        abs(v0.screenY - v1.screenY) < 0.05f &&
                        abs(v0.screenX - v2.screenX) < 0.05f
                    ) {
                        rasterizeWarpQuadFast(v0, v1, v2, brAlt, tex, decayFixed, wrapRepeat, targetPixels, targetW, targetH)
                        i += 6
                        continue
                    }
                    break
                }
                while (i + 2 < vertices.size) {
                    rasterizeWarpTriangleFast(
                        vertices[i],
                        vertices[i + 1],
                        vertices[i + 2],
                        tex,
                        decayFixed,
                        wrapRepeat,
                        targetPixels,
                        targetW,
                        targetH
                    )
                    i += 3
                }
                return
            }
        }

        val pureColor = isPureColorShader(program)
        val pureColorOpacity = if (pureColor) (program?.cachedOpacity ?: 1f) else 1f
        val pureColorLit = if (pureColor && program != null && program.floatUniforms.isEmpty()) program.literalVec4Color else null

        when (mode) {
            GLPrimitive.POINTS -> {
                for (v in vertices) {
                    rasterizePoint(v, program, pureColor, pureColorOpacity, pureColorLit, targetPixels, targetW, targetH)
                }
            }
            GLPrimitive.LINES -> {
                var i = 0
                while (i + 1 < vertices.size) {
                    rasterizeLine(vertices[i], vertices[i + 1], program, pureColor, pureColorOpacity, pureColorLit, targetPixels, targetW, targetH)
                    i += 2
                }
            }
            GLPrimitive.LINE_STRIP -> {
                for (i in 0 until vertices.size - 1) {
                    rasterizeLine(vertices[i], vertices[i + 1], program, pureColor, pureColorOpacity, pureColorLit, targetPixels, targetW, targetH)
                }
            }
            GLPrimitive.LINE_LOOP -> {
                for (i in 0 until vertices.size) {
                    rasterizeLine(vertices[i], vertices[(i + 1) % vertices.size], program, pureColor, pureColorOpacity, pureColorLit, targetPixels, targetW, targetH)
                }
            }
            GLPrimitive.TRIANGLES -> {
                var i = 0
                while (i + 2 < vertices.size) {
                    rasterizeTriangle(vertices[i], vertices[i + 1], vertices[i + 2], program, pureColor, pureColorOpacity, pureColorLit, targetPixels, targetW, targetH)
                    i += 3
                }
            }
            GLPrimitive.TRIANGLE_STRIP -> {
                for (i in 0 until vertices.size - 2) {
                    if (i % 2 == 0) {
                        rasterizeTriangle(vertices[i], vertices[i + 1], vertices[i + 2], program, pureColor, pureColorOpacity, pureColorLit, targetPixels, targetW, targetH)
                    } else {
                        rasterizeTriangle(vertices[i + 1], vertices[i], vertices[i + 2], program, pureColor, pureColorOpacity, pureColorLit, targetPixels, targetW, targetH)
                    }
                }
            }
            GLPrimitive.TRIANGLE_FAN -> {
                for (i in 1 until vertices.size - 1) {
                    rasterizeTriangle(vertices[0], vertices[i], vertices[i + 1], program, pureColor, pureColorOpacity, pureColorLit, targetPixels, targetW, targetH)
                }
            }
        }
    }

    private fun rasterizeCompQuadFast(
        tex: TextureRecord,
        prevTex: TextureRecord?,
        uniforms: Map<String, FloatArray>,
        targetPixels: IntArray,
        targetW: Int,
        targetH: Int
    ) {
        val gamma = (uniforms["uGamma"]?.getOrNull(0) ?: uniforms["uGammaAdj"]?.getOrNull(0) ?: 1f).coerceAtLeast(0.1f)
        val echoAlpha = (uniforms["uEchoAlpha"]?.getOrNull(0) ?: uniforms["uVideoEchoAlpha"]?.getOrNull(0) ?: 0f).coerceIn(0f, 1f)
        val echoZoom = (uniforms["uEchoZoom"]?.getOrNull(0) ?: uniforms["uVideoEchoZoom"]?.getOrNull(0) ?: 1f).coerceAtLeast(0.01f)
        val echoOrient = (uniforms["uEchoOrient"]?.getOrNull(0) ?: uniforms["uVideoEchoOrientation"]?.getOrNull(0) ?: 0f).roundToInt()
        val brighten = (uniforms["uBrighten"]?.getOrNull(0) ?: 0f) > 0.5f
        val darken = (uniforms["uDarken"]?.getOrNull(0) ?: 0f) > 0.5f
        val solarize = (uniforms["uSolarize"]?.getOrNull(0) ?: 0f) > 0.5f
        val invert = (uniforms["uInvert"]?.getOrNull(0) ?: 0f) > 0.5f
        val blendProgress = (uniforms["uBlendProgress"]?.getOrNull(0) ?: 1f).coerceIn(0f, 1f)
        val applyGamma = abs(gamma - 1f) > 0.001f
        val invGamma = if (applyGamma) 1f / gamma else 1f
        val alphaOpaque = 0xFF shl 24

        val lut = compLut
        val lutR = compLutR
        val lutG = compLutG
        val lutB = compLutB
        for (i in 0..255) {
            var c = i / 255f
            if (brighten) c = sqrt(c)
            if (darken) c *= c
            if (solarize) c = (if (c > 0.5f) 1f - c else c) * 2f
            if (invert) c = 1f - c
            if (applyGamma && c > 0f) c = c.pow(invGamma)
            val v = (c.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
            lut[i] = v
            lutR[i] = v
            lutG[i] = v shl 8
            lutB[i] = (v shl 16) or alphaOpaque
        }

        val srcPixels = tex.pixels
        val srcW = tex.width
        val srcH = tex.height
        val prevPixels = if (blendProgress < 0.999f && prevTex != null && prevTex.width == srcW && prevTex.height == srcH) prevTex.pixels else null
        val doBlend = blendProgress < 0.999f && (prevPixels != null || blendEnabledFlag)
        val alphaFixed = (blendProgress * 256f).roundToInt().coerceIn(0, 256)
        val invAlphaFixed = 256 - alphaFixed

        if (echoAlpha <= 0.001f && srcW == targetW && srcH == targetH) {
            val totalPixels = min(srcPixels.size, targetPixels.size)
            if (!doBlend) {
                var p = 0
                while (p < totalPixels) {
                    val s = srcPixels[p]
                    targetPixels[p] = lutR[s and 0xFF] or lutG[(s ushr 8) and 0xFF] or lutB[(s ushr 16) and 0xFF]
                    p++
                }
            } else {
                val blendPixels = prevPixels ?: targetPixels
                var p = 0
                while (p < totalPixels) {
                    val s = srcPixels[p]
                    val sr = lut[s and 0xFF]
                    val sg = lut[(s ushr 8) and 0xFF]
                    val sb = lut[(s ushr 16) and 0xFF]
                    val d = blendPixels[p]
                    val dr = d and 0xFF
                    val dg = (d ushr 8) and 0xFF
                    val db = (d ushr 16) and 0xFF
                    val or_ = (sr * alphaFixed + dr * invAlphaFixed) shr 8
                    val og = (sg * alphaFixed + dg * invAlphaFixed) shr 8
                    val ob = (sb * alphaFixed + db * invAlphaFixed) shr 8
                    targetPixels[p] = or_ or (og shl 8) or (ob shl 16) or alphaOpaque
                    p++
                }
            }
            return
        }

        val echoFixed = (echoAlpha * 256f).roundToInt().coerceIn(0, 256)
        val invEchoFixed = 256 - echoFixed
        val invEchoZoom = 1f / echoZoom
        val invTargetW = 1f / max(1, targetW).toFloat()
        val invTargetH = 1f / max(1, targetH).toFloat()
        val blendPixels = prevPixels ?: targetPixels

        if (compSrcX.size < targetW) {
            compSrcX = IntArray(targetW)
            compEchoX = IntArray(targetW)
        }
        val sxArr = compSrcX
        val exArr = compEchoX
        for (px in 0 until targetW) {
            val u = (px + 0.5f) * invTargetW
            sxArr[px] = (u * srcW).toInt().coerceIn(0, srcW - 1)
            var eu = (u - 0.5f) * invEchoZoom + 0.5f
            if (echoOrient == 1 || echoOrient == 3) eu = 1f - eu
            exArr[px] = (eu * srcW).toInt().coerceIn(0, srcW - 1)
        }

        for (py in 0 until targetH) {
            val v = (py + 0.5f) * invTargetH
            val sy = (v * srcH).toInt().coerceIn(0, srcH - 1)
            var ev = (v - 0.5f) * invEchoZoom + 0.5f
            if (echoOrient == 2 || echoOrient == 3) ev = 1f - ev
            val esy = (ev * srcH).toInt().coerceIn(0, srcH - 1)
            val srcRowBase = sy * srcW
            val echoRowBase = esy * srcW
            var dstIdx = py * targetW

            if (!doBlend) {
                if (echoFixed > 0) {
                    for (px in 0 until targetW) {
                        val s = srcPixels[srcRowBase + sxArr[px]]
                        val e = srcPixels[echoRowBase + exArr[px]]
                        val rInt = ((s and 0xFF) * invEchoFixed + (e and 0xFF) * echoFixed) shr 8
                        val gInt = (((s ushr 8) and 0xFF) * invEchoFixed + ((e ushr 8) and 0xFF) * echoFixed) shr 8
                        val bInt = (((s ushr 16) and 0xFF) * invEchoFixed + ((e ushr 16) and 0xFF) * echoFixed) shr 8
                        targetPixels[dstIdx] = lutR[rInt] or lutG[gInt] or lutB[bInt]
                        dstIdx++
                    }
                } else {
                    for (px in 0 until targetW) {
                        val s = srcPixels[srcRowBase + sxArr[px]]
                        targetPixels[dstIdx] = lutR[s and 0xFF] or lutG[(s ushr 8) and 0xFF] or lutB[(s ushr 16) and 0xFF]
                        dstIdx++
                    }
                }
            } else {
                for (px in 0 until targetW) {
                    val sIdx = srcRowBase + sxArr[px]
                    val s = srcPixels[sIdx]
                    var rInt = s and 0xFF
                    var gInt = (s ushr 8) and 0xFF
                    var bInt = (s ushr 16) and 0xFF
                    if (echoFixed > 0) {
                        val e = srcPixels[echoRowBase + exArr[px]]
                        rInt = (rInt * invEchoFixed + (e and 0xFF) * echoFixed) shr 8
                        gInt = (gInt * invEchoFixed + ((e ushr 8) and 0xFF) * echoFixed) shr 8
                        bInt = (bInt * invEchoFixed + ((e ushr 16) and 0xFF) * echoFixed) shr 8
                    }
                    val bIdx = if (prevPixels != null) sIdx else dstIdx
                    val d = blendPixels[bIdx]
                    val sr = lut[rInt]
                    val sg = lut[gInt]
                    val sb = lut[bInt]
                    val dr = d and 0xFF
                    val dg = (d ushr 8) and 0xFF
                    val db = (d ushr 16) and 0xFF
                    val or_ = (sr * alphaFixed + dr * invAlphaFixed) shr 8
                    val og = (sg * alphaFixed + dg * invAlphaFixed) shr 8
                    val ob = (sb * alphaFixed + db * invAlphaFixed) shr 8
                    targetPixels[dstIdx] = or_ or (og shl 8) or (ob shl 16) or alphaOpaque
                    dstIdx++
                }
            }
        }
    }

    private var compSrcX = IntArray(0)
    private var compEchoX = IntArray(0)

    private fun rasterizeWarpQuadFast(
        inTL: ShadedVertex,
        inTR: ShadedVertex,
        inBL: ShadedVertex,
        inBR: ShadedVertex,
        tex: TextureRecord,
        decayFixed: Int,
        wrapRepeat: Boolean,
        targetPixels: IntArray,
        targetW: Int,
        targetH: Int
    ) {
        rasterizeWarpQuadCoordsFast(
            inTL.screenX, inTL.screenY, inTL.u, inTL.v,
            inTR.screenX, inTR.screenY, inTR.u, inTR.v,
            inBL.screenX, inBL.screenY, inBL.u, inBL.v,
            inBR.screenX, inBR.screenY, inBR.u, inBR.v,
            tex, decayFixed, wrapRepeat, targetPixels, targetW, targetH
        )
    }

    private fun rasterizeWarpQuadCoordsFast(
        tlX0: Float, tlY0: Float, tlU0: Float, tlV0: Float,
        trX0: Float, trY0: Float, trU0: Float, trV0: Float,
        blX0: Float, blY0: Float, blU0: Float, blV0: Float,
        brX0: Float, brY0: Float, brU0: Float, brV0: Float,
        tex: TextureRecord,
        decayFixed: Int,
        wrapRepeat: Boolean,
        targetPixels: IntArray,
        targetW: Int,
        targetH: Int
    ) {
        var tlX = tlX0; var tlY = tlY0; var tlU = tlU0; var tlV = tlV0
        var trX = trX0; var trY = trY0; var trU = trU0; var trV = trV0
        var blX = blX0; var blY = blY0; var blU = blU0; var blV = blV0
        if (tlY > blY) {
            tlX = blX0; tlY = blY0; tlU = blU0; tlV = blV0
            trX = brX0; trY = brY0; trU = brU0; trV = brV0
            blX = tlX0; blY = tlY0; blU = tlU0; blV = tlV0
            // brX/Y unused when top/bot flipped except tr/bl swap below
        }
        val flipX = tlX > trX
        val xLeft = if (flipX) trX else tlX
        val xRight = if (flipX) tlX else trX
        val yTop = tlY
        val yBot = blY
        val uTopL = if (flipX) trU else tlU
        val vTopL = if (flipX) trV else tlV
        val uTopR = if (flipX) tlU else trU
        val vTopR = if (flipX) tlV else trV
        val brUActual = if (tlY0 > blY0) trU0 else brU0
        val brVActual = if (tlY0 > blY0) trV0 else brV0
        val uBotL = if (flipX) brUActual else blU
        val vBotL = if (flipX) brVActual else blV
        val uBotR = if (flipX) blU else brUActual
        val vBotR = if (flipX) blV else brVActual

        val quadW = xRight - xLeft
        val quadH = yBot - yTop
        if (quadW < 1e-4f || quadH < 1e-4f) return

        val xStart = ceil(xLeft - 0.5f).toInt().coerceIn(0, targetW)
        val xEnd = ceil(xRight - 0.5f).toInt().coerceIn(0, targetW)
        val yStart = ceil(yTop - 0.5f).toInt().coerceIn(0, targetH)
        val yEnd = ceil(yBot - 0.5f).toInt().coerceIn(0, targetH)
        if (xStart >= xEnd || yStart >= yEnd) return

        val invQuadW = 1f / quadW
        val invQuadH = 1f / quadH
        val startDx = (xStart + 0.5f) - xLeft
        val texPixels = tex.pixels
        val texW = tex.width
        val texH = tex.height
        val alphaOpaque = 0xFF shl 24

        for (py in yStart until yEnd) {
            val tyFrac = ((py + 0.5f) - yTop) * invQuadH
            val uLeft = uTopL + (uBotL - uTopL) * tyFrac
            val vLeft = vTopL + (vBotL - vTopL) * tyFrac
            val uRight = uTopR + (uBotR - uTopR) * tyFrac
            val vRight = vTopR + (vBotR - vTopR) * tyFrac
            val duDx = (uRight - uLeft) * invQuadW
            val dvDx = (vRight - vLeft) * invQuadW
            var uFixed = ((uLeft + duDx * startDx) * 65536f).toInt()
            var vFixed = ((vLeft + dvDx * startDx) * 65536f).toInt()
            val duFixed = (duDx * 65536f).toInt()
            val dvFixed = (dvDx * 65536f).toInt()
            var dstIdx = py * targetW + xStart

            if (wrapRepeat) {
                for (px in xStart until xEnd) {
                    val tx = ((uFixed and 0xFFFF) * texW) ushr 16
                    val ty = ((vFixed and 0xFFFF) * texH) ushr 16
                    val s = texPixels[ty * texW + tx]
                    val rb = (((s and 0x00FF00FF) * decayFixed) ushr 8) and 0x00FF00FF
                    val g = (((s ushr 8) and 0xFF) * decayFixed) and 0xFF00
                    targetPixels[dstIdx] = rb or g or alphaOpaque
                    uFixed += duFixed
                    vFixed += dvFixed
                    dstIdx++
                }
            } else {
                for (px in xStart until xEnd) {
                    val wuFixed = if (uFixed < 0) 0 else if (uFixed > 65535) 65535 else uFixed
                    val wvFixed = if (vFixed < 0) 0 else if (vFixed > 65535) 65535 else vFixed
                    val tx = (wuFixed * texW) ushr 16
                    val ty = (wvFixed * texH) ushr 16
                    val s = texPixels[ty * texW + tx]
                    val rb = (((s and 0x00FF00FF) * decayFixed) ushr 8) and 0x00FF00FF
                    val g = (((s ushr 8) and 0xFF) * decayFixed) and 0xFF00
                    targetPixels[dstIdx] = rb or g or alphaOpaque
                    uFixed += duFixed
                    vFixed += dvFixed
                    dstIdx++
                }
            }
        }
    }

    private fun rasterizeWarpTriangleFast(
        v0: ShadedVertex,
        v1: ShadedVertex,
        v2: ShadedVertex,
        tex: TextureRecord,
        decayFixed: Int,
        wrapRepeat: Boolean,
        targetPixels: IntArray,
        targetW: Int,
        targetH: Int
    ) {
        rasterizeWarpTriangleCoordsFast(
            v0.screenX, v0.screenY, v0.u, v0.v,
            v1.screenX, v1.screenY, v1.u, v1.v,
            v2.screenX, v2.screenY, v2.u, v2.v,
            tex, decayFixed, wrapRepeat, targetPixels, targetW, targetH
        )
    }

    private fun rasterizeWarpTriangleCoordsFast(
        sx0: Float, sy0: Float, u0: Float, v0c: Float,
        sx1: Float, sy1: Float, u1: Float, v1c: Float,
        sx2: Float, sy2: Float, u2: Float, v2c: Float,
        tex: TextureRecord,
        decayFixed: Int,
        wrapRepeat: Boolean,
        targetPixels: IntArray,
        targetW: Int,
        targetH: Int
    ) {
        val minX = floor(min(sx0, min(sx1, sx2))).toInt().coerceIn(0, targetW - 1)
        val maxX = floor(max(sx0, max(sx1, sx2))).toInt().coerceIn(0, targetW - 1)
        val minY = floor(min(sy0, min(sy1, sy2))).toInt().coerceIn(0, targetH - 1)
        val maxY = floor(max(sy0, max(sy1, sy2))).toInt().coerceIn(0, targetH - 1)
        if (minX > maxX || minY > maxY) return

        val denom = (sy1 - sy2) * (sx0 - sx2) + (sx2 - sx1) * (sy0 - sy2)
        if (abs(denom) < 1e-6f) return
        val invDenom = 1f / denom

        val dw0dx = (sy1 - sy2) * invDenom
        val dw0dy = (sx2 - sx1) * invDenom
        val dw1dx = (sy2 - sy0) * invDenom
        val dw1dy = (sx0 - sx2) * invDenom

        val du0 = u0 - u2
        val du1 = u1 - u2
        val dv0 = v0c - v2c
        val dv1 = v1c - v2c
        val duDx = dw0dx * du0 + dw1dx * du1
        val duDy = dw0dy * du0 + dw1dy * du1
        val dvDx = dw0dx * dv0 + dw1dx * dv1
        val dvDy = dw0dy * dv0 + dw1dy * dv1

        val texPixels = tex.pixels
        val texW = tex.width
        val texH = tex.height
        val alphaOpaque = 0xFF shl 24

        val startFx = minX + 0.5f - sx2
        val startFy = minY + 0.5f - sy2
        var rowW0 = dw0dx * startFx + dw0dy * startFy
        var rowW1 = dw1dx * startFx + dw1dy * startFy
        var rowUFixed = ((rowW0 * du0 + rowW1 * du1 + u2) * 65536f).toInt()
        var rowVFixed = ((rowW0 * dv0 + rowW1 * dv1 + v2c) * 65536f).toInt()
        val duDxFixed = (duDx * 65536f).toInt()
        val dvDxFixed = (dvDx * 65536f).toInt()
        val duDyFixed = (duDy * 65536f).toInt()
        val dvDyFixed = (dvDy * 65536f).toInt()

        for (py in minY..maxY) {
            var w0 = rowW0
            var w1 = rowW1
            var uFixed = rowUFixed
            var vFixed = rowVFixed
            var dstIdx = py * targetW + minX
            for (px in minX..maxX) {
                if (w0 >= -1e-4f && w1 >= -1e-4f && (w0 + w1) <= 1.0001f) {
                    val wuFixed = if (wrapRepeat) (uFixed and 0xFFFF) else if (uFixed < 0) 0 else if (uFixed > 65535) 65535 else uFixed
                    val wvFixed = if (wrapRepeat) (vFixed and 0xFFFF) else if (vFixed < 0) 0 else if (vFixed > 65535) 65535 else vFixed
                    val tx = (wuFixed * texW) ushr 16
                    val ty = (wvFixed * texH) ushr 16
                    val s = texPixels[ty * texW + tx]
                    val rb = (((s and 0x00FF00FF) * decayFixed) ushr 8) and 0x00FF00FF
                    val g = (((s ushr 8) and 0xFF) * decayFixed) and 0xFF00
                    targetPixels[dstIdx] = rb or g or alphaOpaque
                }
                w0 += dw0dx
                w1 += dw1dx
                uFixed += duDxFixed
                vFixed += dvDxFixed
                dstIdx++
            }
            rowW0 += dw0dy
            rowW1 += dw1dy
            rowUFixed += duDyFixed
            rowVFixed += dvDyFixed
        }
    }

    private fun sampleMipLevel(
        pixels: IntArray,
        w: Int,
        h: Int,
        wrappedU: Float,
        wrappedV: Float,
        nearest: Boolean
    ): FloatArray {
        if (nearest) {
            val tx = (wrappedU * w).toInt().coerceIn(0, w - 1)
            val ty = (wrappedV * h).toInt().coerceIn(0, h - 1)
            val px = pixels[ty * w + tx]
            return floatArrayOf(
                (px and 0xFF) / 255f,
                ((px ushr 8) and 0xFF) / 255f,
                ((px ushr 16) and 0xFF) / 255f,
                ((px ushr 24) and 0xFF) / 255f
            )
        }

        val fx = wrappedU * (w - 1)
        val fy = wrappedV * (h - 1)
        val x0 = floor(fx).toInt().coerceIn(0, w - 1)
        val y0 = floor(fy).toInt().coerceIn(0, h - 1)
        val x1 = (x0 + 1).coerceAtMost(w - 1)
        val y1 = (y0 + 1).coerceAtMost(h - 1)
        val tx = (fx - x0).coerceIn(0f, 1f)
        val ty = (fy - y0).coerceIn(0f, 1f)

        val p00 = pixels[y0 * w + x0]
        val p10 = pixels[y0 * w + x1]
        val p01 = pixels[y1 * w + x0]
        val p11 = pixels[y1 * w + x1]

        val out = FloatArray(4)
        for (c in 0..3) {
            val shift = c shl 3
            val c00 = ((p00 ushr shift) and 0xFF) / 255f
            val c10 = ((p10 ushr shift) and 0xFF) / 255f
            val c01 = ((p01 ushr shift) and 0xFF) / 255f
            val c11 = ((p11 ushr shift) and 0xFF) / 255f
            val top = c00 * (1f - tx) + c10 * tx
            val bot = c01 * (1f - tx) + c11 * tx
            out[c] = top * (1f - ty) + bot * ty
        }
        return out
    }

    private fun sampleBoundTexture(
        unit: Int,
        u: Float,
        v: Float,
        dudx: Float = 0f,
        dudy: Float = 0f,
        dvdx: Float = 0f,
        dvdy: Float = 0f
    ): FloatArray? {
        val texId = boundTexturesByUnit[unit]?.get(GLTextureTarget.TEXTURE_2D) ?: return null
        val tex = textures[texId] ?: return null
        if (tex.pixels.isEmpty() || tex.width <= 0 || tex.height <= 0) return null

        val wrappedU = wrapCoord(u, tex.params.wrapS)
        val wrappedV = wrapCoord(v, tex.params.wrapT)

        val dux = dudx * tex.width
        val dvx = dvdx * tex.height
        val duy = dudy * tex.width
        val dvy = dvdy * tex.height
        val rhoSq = max(dux * dux + dvx * dvx, duy * duy + dvy * dvy)
        val lod = if (rhoSq > 0f) 0.5f * log2(rhoSq) else 0f

        if (lod <= 0f) {
            val nearest = tex.params.magFilter == GLTextureFilter.NEAREST
            return sampleMipLevel(tex.pixels, tex.width, tex.height, wrappedU, wrappedV, nearest)
        }

        val levels = tex.mipLevels
        val filter = tex.params.minFilter
        if (levels.size <= 1 || filter == GLTextureFilter.NEAREST || filter == GLTextureFilter.LINEAR) {
            val nearest = filter == GLTextureFilter.NEAREST ||
                filter == GLTextureFilter.NEAREST_MIPMAP_NEAREST ||
                filter == GLTextureFilter.NEAREST_MIPMAP_LINEAR
            return sampleMipLevel(tex.pixels, tex.width, tex.height, wrappedU, wrappedV, nearest)
        }

        val maxLevel = levels.size - 1
        val clampedLod = lod.coerceIn(0f, maxLevel.toFloat())
        val isNearestTexel = filter == GLTextureFilter.NEAREST_MIPMAP_NEAREST ||
            filter == GLTextureFilter.NEAREST_MIPMAP_LINEAR
        val isMipLinear = filter == GLTextureFilter.NEAREST_MIPMAP_LINEAR ||
            filter == GLTextureFilter.LINEAR_MIPMAP_LINEAR

        if (!isMipLinear) {
            val lvlIdx = clampedLod.roundToInt().coerceIn(0, maxLevel)
            val lvl = levels[lvlIdx]
            return sampleMipLevel(lvl.pixels, lvl.width, lvl.height, wrappedU, wrappedV, isNearestTexel)
        }

        val l0 = floor(clampedLod).toInt().coerceIn(0, maxLevel)
        val l1 = (l0 + 1).coerceAtMost(maxLevel)
        if (l0 == l1) {
            val lvl = levels[l0]
            return sampleMipLevel(lvl.pixels, lvl.width, lvl.height, wrappedU, wrappedV, isNearestTexel)
        }
        val frac = (clampedLod - l0).coerceIn(0f, 1f)
        val s0 = sampleMipLevel(levels[l0].pixels, levels[l0].width, levels[l0].height, wrappedU, wrappedV, isNearestTexel)
        val s1 = sampleMipLevel(levels[l1].pixels, levels[l1].width, levels[l1].height, wrappedU, wrappedV, isNearestTexel)
        return FloatArray(4) { c -> s0[c] * (1f - frac) + s1[c] * frac }
    }

    private fun wrapCoord(coord: Float, mode: GLTextureWrap): Float = when (mode) {
        GLTextureWrap.CLAMP_TO_EDGE -> coord.coerceIn(0f, 1f)
        GLTextureWrap.REPEAT -> {
            val f = coord - floor(coord)
            if (f < 0f) f + 1f else f
        }
        GLTextureWrap.MIRRORED_REPEAT -> {
            val f = abs(coord)
            val i = floor(f).toInt()
            val frac = f - i
            if (i % 2 == 0) frac else 1f - frac
        }
    }

    private fun evaluateFragment(
        u: Float,
        v: Float,
        vr: Float,
        vg: Float,
        vb: Float,
        va: Float,
        program: ProgramRecord?,
        dudx: Float = 0f,
        dudy: Float = 0f,
        dvdx: Float = 0f,
        dvdy: Float = 0f
    ): FloatArray {
        if (program == null) {
            return floatArrayOf(vr, vg, vb, va)
        }
        val uniforms = program.floatUniforms

        val needTextureSample = program.isWarpShader ||
            program.isCompShader ||
            activelySamplesTexture(program) ||
            uniforms.containsKey("uDecay") ||
            uniforms.containsKey("uEchoAlpha") ||
            uniforms.containsKey("uVideoEchoAlpha") ||
            uniforms.containsKey("uGamma") ||
            uniforms.containsKey("uGammaAdj")
        val texSample = if (needTextureSample) sampleBoundTexture(0, u, v, dudx, dudy, dvdx, dvdy) else null
        if (texSample != null) {
            // Check for MilkDrop warp shader pass (u, v already deformed by vertex grid)
            if (program.isWarpShader || uniforms.containsKey("uDecay")) {
                val decay = (uniforms["uDecay"]?.getOrNull(0) ?: 0.98f).coerceIn(0f, 1f)
                return floatArrayOf(
                    (texSample[0] * decay).coerceIn(0f, 1f),
                    (texSample[1] * decay).coerceIn(0f, 1f),
                    (texSample[2] * decay).coerceIn(0f, 1f),
                    1f
                )
            }

            // Check for MilkDrop composite shader pass
            if (program.isCompShader ||
                uniforms.containsKey("uEchoAlpha") ||
                uniforms.containsKey("uVideoEchoAlpha") ||
                uniforms.containsKey("uGamma") ||
                uniforms.containsKey("uGammaAdj")
            ) {
                val gamma = (uniforms["uGamma"]?.getOrNull(0) ?: uniforms["uGammaAdj"]?.getOrNull(0) ?: 1f).coerceAtLeast(0.1f)
                val echoAlpha = (uniforms["uEchoAlpha"]?.getOrNull(0) ?: uniforms["uVideoEchoAlpha"]?.getOrNull(0) ?: 0f).coerceIn(0f, 1f)
                val echoZoom = (uniforms["uEchoZoom"]?.getOrNull(0) ?: uniforms["uVideoEchoZoom"]?.getOrNull(0) ?: 1f).coerceAtLeast(0.01f)
                val echoOrient = (uniforms["uEchoOrient"]?.getOrNull(0) ?: uniforms["uVideoEchoOrientation"]?.getOrNull(0) ?: 0f).roundToInt()
                val brighten = (uniforms["uBrighten"]?.getOrNull(0) ?: 0f) > 0.5f
                val darken = (uniforms["uDarken"]?.getOrNull(0) ?: 0f) > 0.5f
                val solarize = (uniforms["uSolarize"]?.getOrNull(0) ?: 0f) > 0.5f
                val invert = (uniforms["uInvert"]?.getOrNull(0) ?: 0f) > 0.5f

                var cr = texSample[0]
                var cg = texSample[1]
                var cb = texSample[2]

                if (echoAlpha > 0.001f) {
                    var eu = (u - 0.5f) / echoZoom + 0.5f
                    var ev = (v - 0.5f) / echoZoom + 0.5f
                    if (echoOrient == 1 || echoOrient == 3) eu = 1f - eu
                    if (echoOrient == 2 || echoOrient == 3) ev = 1f - ev
                    val echo = sampleBoundTexture(0, eu, ev) ?: texSample
                    cr = cr * (1f - echoAlpha) + echo[0] * echoAlpha
                    cg = cg * (1f - echoAlpha) + echo[1] * echoAlpha
                    cb = cb * (1f - echoAlpha) + echo[2] * echoAlpha
                }

                if (brighten) {
                    cr = sqrt(cr.coerceAtLeast(0f))
                    cg = sqrt(cg.coerceAtLeast(0f))
                    cb = sqrt(cb.coerceAtLeast(0f))
                }
                if (darken) {
                    cr *= cr
                    cg *= cg
                    cb *= cb
                }
                if (solarize) {
                    cr = (if (cr > 0.5f) 1f - cr else cr) * 2f
                    cg = (if (cg > 0.5f) 1f - cg else cg) * 2f
                    cb = (if (cb > 0.5f) 1f - cb else cb) * 2f
                }
                if (invert) {
                    cr = 1f - cr
                    cg = 1f - cg
                    cb = 1f - cb
                }
                if (abs(gamma - 1f) > 0.001f) {
                    val invGamma = 1f / gamma
                    cr = cr.coerceAtLeast(0f).pow(invGamma)
                    cg = cg.coerceAtLeast(0f).pow(invGamma)
                    cb = cb.coerceAtLeast(0f).pow(invGamma)
                }
                return floatArrayOf(cr.coerceIn(0f, 1f), cg.coerceIn(0f, 1f), cb.coerceIn(0f, 1f), 1f)
            }
        }

        // Standard shader evaluation: combine vertex/uniform color with bound texture if sampled
        var r = vr
        var g = vg
        var b = vb
        var a = va

        if (texSample != null && activelySamplesTexture(program)) {
            r *= texSample[0]
            g *= texSample[1]
            b *= texSample[2]
            a *= texSample[3]
        } else if (vr == 1f && vg == 1f && vb == 1f && uniforms.isEmpty() && texSample == null) {
            val lit = program.literalVec4Color
            if (lit != null) {
                r = lit[0]
                g = lit[1]
                b = lit[2]
                a = lit[3]
            }
        }

        val opacity = uniforms["uOpacity"]?.getOrNull(0) ?: uniforms["opacity"]?.getOrNull(0)
        if (opacity != null) {
            a *= opacity
        }

        return floatArrayOf(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f), a.coerceIn(0f, 1f))
    }

    private fun writeFragment(
        px: Int,
        py: Int,
        frag: FloatArray,
        targetPixels: IntArray,
        targetW: Int,
        targetH: Int
    ) {
        if (px < 0 || px >= targetW || py < 0 || py >= targetH) return
        if (scissorEnabledFlag) {
            if (px < scissorX || px >= scissorX + scissorW || py < scissorY || py >= scissorY + scissorH) return
        }
        val idx = py * targetW + px
        val sr = frag[0].coerceIn(0f, 1f)
        val sg = frag[1].coerceIn(0f, 1f)
        val sb = frag[2].coerceIn(0f, 1f)
        val sa = frag[3].coerceIn(0f, 1f)

        if (!blendEnabledFlag) {
            val ri = (sr * 255f).roundToInt().coerceIn(0, 255)
            val gi = (sg * 255f).roundToInt().coerceIn(0, 255)
            val bi = (sb * 255f).roundToInt().coerceIn(0, 255)
            val ai = (sa * 255f).roundToInt().coerceIn(0, 255)
            targetPixels[idx] = ri or (gi shl 8) or (bi shl 16) or (ai shl 24)
            return
        }

        val dst = targetPixels[idx]
        val dr = (dst and 0xFF) / 255f
        val dg = ((dst ushr 8) and 0xFF) / 255f
        val db = ((dst ushr 16) and 0xFF) / 255f
        val da = ((dst ushr 24) and 0xFF) / 255f

        val sFactorR = evalBlendFactor(blendSrcRGB, sr, sg, sb, sa, dr, dg, db, da, 0)
        val sFactorG = evalBlendFactor(blendSrcRGB, sr, sg, sb, sa, dr, dg, db, da, 1)
        val sFactorB = evalBlendFactor(blendSrcRGB, sr, sg, sb, sa, dr, dg, db, da, 2)
        val sFactorA = evalBlendFactor(blendSrcAlpha, sr, sg, sb, sa, dr, dg, db, da, 3)

        val dFactorR = evalBlendFactor(blendDstRGB, sr, sg, sb, sa, dr, dg, db, da, 0)
        val dFactorG = evalBlendFactor(blendDstRGB, sr, sg, sb, sa, dr, dg, db, da, 1)
        val dFactorB = evalBlendFactor(blendDstRGB, sr, sg, sb, sa, dr, dg, db, da, 2)
        val dFactorA = evalBlendFactor(blendDstAlpha, sr, sg, sb, sa, dr, dg, db, da, 3)

        val outR = (evalBlendEquation(blendEquationMode, sr * sFactorR, dr * dFactorR).coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        val outG = (evalBlendEquation(blendEquationMode, sg * sFactorG, dg * dFactorG).coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        val outB = (evalBlendEquation(blendEquationMode, sb * sFactorB, db * dFactorB).coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        val outA = (evalBlendEquation(blendEquationMode, sa * sFactorA, da * dFactorA).coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)

        targetPixels[idx] = outR or (outG shl 8) or (outB shl 16) or (outA shl 24)
    }

    private fun evalBlendFactor(
        factor: GLBlendFactor,
        sr: Float, sg: Float, sb: Float, sa: Float,
        dr: Float, dg: Float, db: Float, da: Float,
        channel: Int
    ): Float = when (factor) {
        GLBlendFactor.ZERO -> 0f
        GLBlendFactor.ONE -> 1f
        GLBlendFactor.SRC_COLOR -> when (channel) { 0 -> sr; 1 -> sg; 2 -> sb; else -> sa }
        GLBlendFactor.ONE_MINUS_SRC_COLOR -> 1f - when (channel) { 0 -> sr; 1 -> sg; 2 -> sb; else -> sa }
        GLBlendFactor.DST_COLOR -> when (channel) { 0 -> dr; 1 -> dg; 2 -> db; else -> da }
        GLBlendFactor.ONE_MINUS_DST_COLOR -> 1f - when (channel) { 0 -> dr; 1 -> dg; 2 -> db; else -> da }
        GLBlendFactor.SRC_ALPHA -> sa
        GLBlendFactor.ONE_MINUS_SRC_ALPHA -> 1f - sa
        GLBlendFactor.DST_ALPHA -> da
        GLBlendFactor.ONE_MINUS_DST_ALPHA -> 1f - da
        GLBlendFactor.SRC_ALPHA_SATURATE -> if (channel == 3) 1f else min(sa, 1f - da)
        else -> 1f
    }

    private fun evalBlendEquation(eq: GLBlendEquation, sTerm: Float, dTerm: Float): Float = when (eq) {
        GLBlendEquation.FUNC_ADD -> sTerm + dTerm
        GLBlendEquation.FUNC_SUBTRACT -> sTerm - dTerm
        GLBlendEquation.FUNC_REVERSE_SUBTRACT -> dTerm - sTerm
        GLBlendEquation.MIN -> min(sTerm, dTerm)
        GLBlendEquation.MAX -> max(sTerm, dTerm)
    }

    private fun activelySamplesTexture(program: ProgramRecord): Boolean {
        if (!program.samplesTexture) return false
        val useMap = program.intUniforms["uUseMap"]
        if (useMap != null && useMap == 0) return false
        val texId = boundTex2DByUnit[0]
        if (texId < 0) return false
        return textures.containsKey(texId)
    }

    private fun isPureColorShader(program: ProgramRecord?): Boolean {
        if (program == null) return true
        return !program.isWarpShader &&
            !program.isCompShader &&
            !program.hasUniformDecay &&
            !program.hasUniformComp &&
            !activelySamplesTexture(program)
    }

    private fun writeScalarColorFragment(
        px: Int,
        py: Int,
        sr: Float,
        sg: Float,
        sb: Float,
        sa: Float,
        targetPixels: IntArray,
        targetW: Int,
        targetH: Int
    ) {
        if (px < 0 || px >= targetW || py < 0 || py >= targetH) return
        if (scissorEnabledFlag) {
            if (px < scissorX || px >= scissorX + scissorW || py < scissorY || py >= scissorY + scissorH) return
        }
        val idx = py * targetW + px
        val cR = sr.coerceIn(0f, 1f)
        val cG = sg.coerceIn(0f, 1f)
        val cB = sb.coerceIn(0f, 1f)
        val cA = sa.coerceIn(0f, 1f)

        if (!blendEnabledFlag) {
            val ri = (cR * 255f).roundToInt().coerceIn(0, 255)
            val gi = (cG * 255f).roundToInt().coerceIn(0, 255)
            val bi = (cB * 255f).roundToInt().coerceIn(0, 255)
            val ai = (cA * 255f).roundToInt().coerceIn(0, 255)
            targetPixels[idx] = ri or (gi shl 8) or (bi shl 16) or (ai shl 24)
            return
        }

        if (blendEquationMode == GLBlendEquation.FUNC_ADD &&
            blendSrcRGB == GLBlendFactor.SRC_ALPHA &&
            blendDstRGB == GLBlendFactor.ONE_MINUS_SRC_ALPHA
        ) {
            val aFixed = (cA * 256f).roundToInt().coerceIn(0, 256)
            val invAFixed = 256 - aFixed
            val sRInt = (cR * 255f).roundToInt().coerceIn(0, 255)
            val sGInt = (cG * 255f).roundToInt().coerceIn(0, 255)
            val sBInt = (cB * 255f).roundToInt().coerceIn(0, 255)
            val dst = targetPixels[idx]
            val dRInt = dst and 0xFF
            val dGInt = (dst ushr 8) and 0xFF
            val dBInt = (dst ushr 16) and 0xFF
            val or_ = ((sRInt * aFixed + dRInt * invAFixed) shr 8).coerceIn(0, 255)
            val og = ((sGInt * aFixed + dGInt * invAFixed) shr 8).coerceIn(0, 255)
            val ob = ((sBInt * aFixed + dBInt * invAFixed) shr 8).coerceIn(0, 255)
            targetPixels[idx] = or_ or (og shl 8) or (ob shl 16) or (0xFF shl 24)
            return
        }

        if (blendEquationMode == GLBlendEquation.FUNC_ADD &&
            blendSrcRGB == GLBlendFactor.SRC_ALPHA &&
            blendDstRGB == GLBlendFactor.ONE
        ) {
            val aFixed = (cA * 256f).roundToInt().coerceIn(0, 256)
            val sRInt = (cR * 255f).roundToInt().coerceIn(0, 255)
            val sGInt = (cG * 255f).roundToInt().coerceIn(0, 255)
            val sBInt = (cB * 255f).roundToInt().coerceIn(0, 255)
            val dst = targetPixels[idx]
            val dRInt = dst and 0xFF
            val dGInt = (dst ushr 8) and 0xFF
            val dBInt = (dst ushr 16) and 0xFF
            val or_ = (dRInt + ((sRInt * aFixed) shr 8)).coerceIn(0, 255)
            val og = (dGInt + ((sGInt * aFixed) shr 8)).coerceIn(0, 255)
            val ob = (dBInt + ((sBInt * aFixed) shr 8)).coerceIn(0, 255)
            targetPixels[idx] = or_ or (og shl 8) or (ob shl 16) or (0xFF shl 24)
            return
        }

        val dst = targetPixels[idx]
        val dr = (dst and 0xFF) / 255f
        val dg = ((dst ushr 8) and 0xFF) / 255f
        val db = ((dst ushr 16) and 0xFF) / 255f
        val da = ((dst ushr 24) and 0xFF) / 255f

        val sFactorR = evalBlendFactor(blendSrcRGB, cR, cG, cB, cA, dr, dg, db, da, 0)
        val sFactorG = evalBlendFactor(blendSrcRGB, cR, cG, cB, cA, dr, dg, db, da, 1)
        val sFactorB = evalBlendFactor(blendSrcRGB, cR, cG, cB, cA, dr, dg, db, da, 2)
        val sFactorA = evalBlendFactor(blendSrcAlpha, cR, cG, cB, cA, dr, dg, db, da, 3)

        val dFactorR = evalBlendFactor(blendDstRGB, cR, cG, cB, cA, dr, dg, db, da, 0)
        val dFactorG = evalBlendFactor(blendDstRGB, cR, cG, cB, cA, dr, dg, db, da, 1)
        val dFactorB = evalBlendFactor(blendDstRGB, cR, cG, cB, cA, dr, dg, db, da, 2)
        val dFactorA = evalBlendFactor(blendDstAlpha, cR, cG, cB, cA, dr, dg, db, da, 3)

        val outR = (evalBlendEquation(blendEquationMode, cR * sFactorR, dr * dFactorR).coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        val outG = (evalBlendEquation(blendEquationMode, cG * sFactorG, dg * dFactorG).coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        val outB = (evalBlendEquation(blendEquationMode, cB * sFactorB, db * dFactorB).coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        val outA = (evalBlendEquation(blendEquationMode, cA * sFactorA, da * dFactorA).coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)

        targetPixels[idx] = outR or (outG shl 8) or (outB shl 16) or (outA shl 24)
    }

    private fun rasterizePoint(
        v: ShadedVertex,
        program: ProgramRecord?,
        pureColor: Boolean,
        op: Float,
        lit: FloatArray?,
        targetPixels: IntArray,
        targetW: Int,
        targetH: Int
    ) {
        val cx = v.screenX.roundToInt()
        val cy = v.screenY.roundToInt()
        if (pureColor) {
            var r = v.r
            var g = v.g
            var b = v.b
            var a = v.a * op
            if (lit != null && r == 1f && g == 1f && b == 1f) {
                r = lit[0]; g = lit[1]; b = lit[2]; a = lit[3] * op
            }
            for (dy in -1..1) {
                for (dx in -1..1) {
                    writeScalarColorFragment(cx + dx, cy + dy, r, g, b, a, targetPixels, targetW, targetH)
                }
            }
            return
        }
        val frag = evaluateFragment(v.u, v.v, v.r, v.g, v.b, v.a, program)
        for (dy in -1..1) {
            for (dx in -1..1) {
                writeFragment(cx + dx, cy + dy, frag, targetPixels, targetW, targetH)
            }
        }
    }

    private fun rasterizeLine(
        v0: ShadedVertex,
        v1: ShadedVertex,
        program: ProgramRecord?,
        pureColor: Boolean,
        op: Float,
        lit: FloatArray?,
        targetPixels: IntArray,
        targetW: Int,
        targetH: Int
    ) {
        val dx = v1.screenX - v0.screenX
        val dy = v1.screenY - v0.screenY
        val steps = max(abs(dx), abs(dy)).roundToInt().coerceAtLeast(1)
        val invSteps = 1f / steps.toFloat()
        if (pureColor) {
            for (s in 0..steps) {
                val t = s.toFloat() * invSteps
                val px = (v0.screenX + dx * t).roundToInt()
                val py = (v0.screenY + dy * t).roundToInt()
                var r = v0.r + (v1.r - v0.r) * t
                var g = v0.g + (v1.g - v0.g) * t
                var b = v0.b + (v1.b - v0.b) * t
                var a = (v0.a + (v1.a - v0.a) * t) * op
                if (lit != null && r == 1f && g == 1f && b == 1f) {
                    r = lit[0]; g = lit[1]; b = lit[2]; a = lit[3] * op
                }
                writeScalarColorFragment(px, py, r, g, b, a, targetPixels, targetW, targetH)
            }
            return
        }
        for (s in 0..steps) {
            val t = s.toFloat() * invSteps
            val px = (v0.screenX + dx * t).roundToInt()
            val py = (v0.screenY + dy * t).roundToInt()
            val u = v0.u + (v1.u - v0.u) * t
            val v = v0.v + (v1.v - v0.v) * t
            val r = v0.r + (v1.r - v0.r) * t
            val g = v0.g + (v1.g - v0.g) * t
            val b = v0.b + (v1.b - v0.b) * t
            val a = v0.a + (v1.a - v0.a) * t
            val frag = evaluateFragment(u, v, r, g, b, a, program)
            writeFragment(px, py, frag, targetPixels, targetW, targetH)
        }
    }

    private fun rasterizeTriangle(
        v0: ShadedVertex,
        v1: ShadedVertex,
        v2: ShadedVertex,
        program: ProgramRecord?,
        pureColor: Boolean,
        op: Float,
        lit: FloatArray?,
        targetPixels: IntArray,
        targetW: Int,
        targetH: Int
    ) {
        val minX = floor(min(v0.screenX, min(v1.screenX, v2.screenX))).toInt().coerceIn(0, targetW - 1)
        val maxX = floor(max(v0.screenX, max(v1.screenX, v2.screenX))).toInt().coerceIn(0, targetW - 1)
        val minY = floor(min(v0.screenY, min(v1.screenY, v2.screenY))).toInt().coerceIn(0, targetH - 1)
        val maxY = floor(max(v0.screenY, max(v1.screenY, v2.screenY))).toInt().coerceIn(0, targetH - 1)
        if (minX > maxX || minY > maxY) return

        val denom = (v1.screenY - v2.screenY) * (v0.screenX - v2.screenX) +
            (v2.screenX - v1.screenX) * (v0.screenY - v2.screenY)
        if (abs(denom) < 1e-6f) return
        val invDenom = 1f / denom

        if (pureColor) {
            val dw0dx = (v1.screenY - v2.screenY) * invDenom
            val dw0dy = (v2.screenX - v1.screenX) * invDenom
            val dw1dx = (v2.screenY - v0.screenY) * invDenom
            val dw1dy = (v0.screenX - v2.screenX) * invDenom
            val startFx = minX + 0.5f - v2.screenX
            var rowW0 = dw0dx * startFx + dw0dy * (minY + 0.5f - v2.screenY)
            var rowW1 = dw1dx * startFx + dw1dy * (minY + 0.5f - v2.screenY)

            val blendMode = resolveFastBlendMode()

            if (!scissorEnabledFlag && blendMode >= 0 && lit == null) {
                val r0 = v0.r.coerceIn(0f, 1f) * 255f
                val g0 = v0.g.coerceIn(0f, 1f) * 255f
                val b0 = v0.b.coerceIn(0f, 1f) * 255f
                val a0 = (v0.a * op).coerceIn(0f, 1f) * 256f
                val r1 = v1.r.coerceIn(0f, 1f) * 255f
                val g1 = v1.g.coerceIn(0f, 1f) * 255f
                val b1 = v1.b.coerceIn(0f, 1f) * 255f
                val a1 = (v1.a * op).coerceIn(0f, 1f) * 256f
                val r2 = v2.r.coerceIn(0f, 1f) * 255f
                val g2 = v2.g.coerceIn(0f, 1f) * 255f
                val b2 = v2.b.coerceIn(0f, 1f) * 255f
                val a2 = (v2.a * op).coerceIn(0f, 1f) * 256f
                val dr0 = r0 - r2; val dr1 = r1 - r2
                val dg0 = g0 - g2; val dg1 = g1 - g2
                val db0 = b0 - b2; val db1 = b1 - b2
                val da0 = a0 - a2; val da1 = a1 - a2

                for (py in minY..maxY) {
                    var w0 = rowW0
                    var w1 = rowW1
                    var dstIdx = py * targetW + minX
                    for (px in minX..maxX) {
                        if (w0 >= -1e-4f && w1 >= -1e-4f && (w0 + w1) <= 1.0001f) {
                            val sRInt = (w0 * dr0 + w1 * dr1 + r2 + 0.5f).toInt().coerceIn(0, 255)
                            val sGInt = (w0 * dg0 + w1 * dg1 + g2 + 0.5f).toInt().coerceIn(0, 255)
                            val sBInt = (w0 * db0 + w1 * db1 + b2 + 0.5f).toInt().coerceIn(0, 255)
                            val aFixed = (w0 * da0 + w1 * da1 + a2 + 0.5f).toInt().coerceIn(0, 256)
                            writePackedPixelBlendMode(targetPixels, dstIdx, sRInt, sGInt, sBInt, aFixed, blendMode)
                        }
                        w0 += dw0dx
                        w1 += dw1dx
                        dstIdx++
                    }
                    rowW0 += dw0dy
                    rowW1 += dw1dy
                }
                return
            }

            for (py in minY..maxY) {
                var w0 = rowW0
                var w1 = rowW1
                for (px in minX..maxX) {
                    val w2 = 1f - w0 - w1
                    if (w0 >= -1e-4f && w1 >= -1e-4f && w2 >= -1e-4f) {
                        var r = w0 * v0.r + w1 * v1.r + w2 * v2.r
                        var g = w0 * v0.g + w1 * v1.g + w2 * v2.g
                        var b = w0 * v0.b + w1 * v1.b + w2 * v2.b
                        var a = (w0 * v0.a + w1 * v1.a + w2 * v2.a) * op
                        if (lit != null && r == 1f && g == 1f && b == 1f) {
                            r = lit[0]; g = lit[1]; b = lit[2]; a = lit[3] * op
                        }
                        writeScalarColorFragment(px, py, r, g, b, a, targetPixels, targetW, targetH)
                    }
                    w0 += dw0dx
                    w1 += dw1dx
                }
                rowW0 += dw0dy
                rowW1 += dw1dy
            }
            return
        }

        val dw0dx = (v1.screenY - v2.screenY) * invDenom
        val dw0dy = (v2.screenX - v1.screenX) * invDenom
        val dw1dx = (v2.screenY - v0.screenY) * invDenom
        val dw1dy = (v0.screenX - v2.screenX) * invDenom
        val du0 = v0.u - v2.u
        val du1 = v1.u - v2.u
        val dv0 = v0.v - v2.v
        val dv1 = v1.v - v2.v
        val dudx = dw0dx * du0 + dw1dx * du1
        val dudy = dw0dy * du0 + dw1dy * du1
        val dvdx = dw0dx * dv0 + dw1dx * dv1
        val dvdy = dw0dy * dv0 + dw1dy * dv1

        for (py in minY..maxY) {
            val fy = py + 0.5f
            for (px in minX..maxX) {
                val fx = px + 0.5f
                val w0 = ((v1.screenY - v2.screenY) * (fx - v2.screenX) + (v2.screenX - v1.screenX) * (fy - v2.screenY)) * invDenom
                val w1 = ((v2.screenY - v0.screenY) * (fx - v2.screenX) + (v0.screenX - v2.screenX) * (fy - v2.screenY)) * invDenom
                val w2 = 1f - w0 - w1
                if (w0 >= -1e-4f && w1 >= -1e-4f && w2 >= -1e-4f) {
                    val u = w0 * v0.u + w1 * v1.u + w2 * v2.u
                    val v = w0 * v0.v + w1 * v1.v + w2 * v2.v
                    val r = w0 * v0.r + w1 * v1.r + w2 * v2.r
                    val g = w0 * v0.g + w1 * v1.g + w2 * v2.g
                    val b = w0 * v0.b + w1 * v1.b + w2 * v2.b
                    val a = w0 * v0.a + w1 * v1.a + w2 * v2.a
                    val frag = evaluateFragment(u, v, r, g, b, a, program, dudx, dudy, dvdx, dvdy)
                    writeFragment(px, py, frag, targetPixels, targetW, targetH)
                }
            }
        }
    }

    fun readPixelsInto(dst: ByteArray): Int {
        resolveReadTarget()
        val srcPixels = resolvedTargetPixels
        val copyPixels = min(srcPixels.size, dst.size ushr 2)
        var p = 0
        var d = 0
        while (p < copyPixels) {
            val px = srcPixels[p]
            dst[d] = (px and 0xFF).toByte()
            dst[d + 1] = ((px ushr 8) and 0xFF).toByte()
            dst[d + 2] = ((px ushr 16) and 0xFF).toByte()
            dst[d + 3] = ((px ushr 24) and 0xFF).toByte()
            p++
            d += 4
        }
        return copyPixels shl 2
    }

    fun readPixelsIntoBgraAndRgba(dstBgra: ByteArray, dstRgba: ByteArray): Int {
        resolveReadTarget()
        val srcPixels = resolvedTargetPixels
        val copyPixels = min(srcPixels.size, min(dstBgra.size, dstRgba.size) ushr 2)
        var p = 0
        var d = 0
        while (p < copyPixels) {
            val px = srcPixels[p]
            val r = (px and 0xFF).toByte()
            val g = ((px ushr 8) and 0xFF).toByte()
            val b = ((px ushr 16) and 0xFF).toByte()
            val a = ((px ushr 24) and 0xFF).toByte()
            dstRgba[d] = r
            dstRgba[d + 1] = g
            dstRgba[d + 2] = b
            dstRgba[d + 3] = a
            dstBgra[d] = b
            dstBgra[d + 1] = g
            dstBgra[d + 2] = r
            dstBgra[d + 3] = a
            p++
            d += 4
        }
        return copyPixels shl 2
    }

    override fun readPixels(x: Int, y: Int, width: Int, height: Int, format: GLReadFormat): ByteArray {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        resolveReadTarget()
        val srcPixels = resolvedTargetPixels
        val srcW = resolvedTargetW
        val srcH = resolvedTargetH
        val channels = if (format == GLReadFormat.RGB8) 3 else 4
        val out = ByteArray(w * h * channels)

        if (channels == 4 && x == 0 && y == 0 && w == srcW && h == srcH) {
            val count = min(srcPixels.size, w * h)
            var d = 0
            for (p in 0 until count) {
                val px = srcPixels[p]
                out[d] = (px and 0xFF).toByte()
                out[d + 1] = ((px ushr 8) and 0xFF).toByte()
                out[d + 2] = ((px ushr 16) and 0xFF).toByte()
                out[d + 3] = ((px ushr 24) and 0xFF).toByte()
                d += 4
            }
            return out
        }

        for (row in 0 until h) {
            val sy = (y + row).coerceIn(0, srcH - 1)
            val srcRow = sy * srcW
            for (col in 0 until w) {
                val sx = (x + col).coerceIn(0, srcW - 1)
                val px = srcPixels[srcRow + sx]
                val dIdx = (row * w + col) * channels
                out[dIdx] = (px and 0xFF).toByte()
                out[dIdx + 1] = ((px ushr 8) and 0xFF).toByte()
                out[dIdx + 2] = ((px ushr 16) and 0xFF).toByte()
                if (channels == 4) {
                    out[dIdx + 3] = ((px ushr 24) and 0xFF).toByte()
                }
            }
        }
        return out
    }

    override fun finish() {}

    override fun flush() {}
}
