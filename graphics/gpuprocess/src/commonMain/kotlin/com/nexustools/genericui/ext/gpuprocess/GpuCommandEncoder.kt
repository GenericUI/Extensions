package com.nexustools.genericui.ext.gpuprocess

/**
 * Batched little-endian binary command buffer encoder and decoder for out-of-process GPU
 * submissions (`GCMD` v1).
 */
class GpuCommandEncoder(initialCapacity: Int = 1024) {
    private var buffer = ByteArray(initialCapacity.coerceAtLeast(64))
    private var writePos = HEADER_SIZE_BYTES

    var commandCount: Int = 0
        private set

    init {
        writeHeader()
    }

    fun reset() {
        writePos = HEADER_SIZE_BYTES
        commandCount = 0
        writeHeader()
    }

    fun createBuffer(bufferId: Long, sizeBytes: Int, usageMask: Int = 0): GpuCommandEncoder =
        appendCommand(
            op = GpuCommandOp.CREATE_BUFFER,
            resourceId = bufferId,
            arg0 = sizeBytes,
            arg1 = usageMask
        )

    fun updateBuffer(bufferId: Long, offsetBytes: Int = 0, data: ByteArray): GpuCommandEncoder =
        appendCommand(
            op = GpuCommandOp.UPDATE_BUFFER,
            resourceId = bufferId,
            arg0 = offsetBytes,
            arg1 = data.size,
            payload = data
        )

    fun destroyBuffer(bufferId: Long): GpuCommandEncoder =
        appendCommand(
            op = GpuCommandOp.DESTROY_BUFFER,
            resourceId = bufferId
        )

    fun createTexture(
        textureId: Long,
        width: Int,
        height: Int,
        formatOrdinal: Int = 0,
        usageMask: Int = 0
    ): GpuCommandEncoder = appendCommand(
        op = GpuCommandOp.CREATE_TEXTURE,
        resourceId = textureId,
        arg0 = width,
        arg1 = height,
        arg2 = formatOrdinal,
        arg3 = usageMask
    )

    fun uploadTexture(
        textureId: Long,
        width: Int,
        height: Int,
        rgbaBytes: ByteArray
    ): GpuCommandEncoder = appendCommand(
        op = GpuCommandOp.UPLOAD_TEXTURE,
        resourceId = textureId,
        arg0 = width,
        arg1 = height,
        arg2 = rgbaBytes.size,
        payload = rgbaBytes
    )

    fun destroyTexture(textureId: Long): GpuCommandEncoder =
        appendCommand(
            op = GpuCommandOp.DESTROY_TEXTURE,
            resourceId = textureId
        )

    fun createShaderSpirv(
        shaderId: Long,
        spirvBytes: ByteArray,
        label: String = ""
    ): GpuCommandEncoder = appendCommand(
        op = GpuCommandOp.CREATE_SHADER_SPIRV,
        resourceId = shaderId,
        arg0 = spirvBytes.size,
        label = label,
        payload = spirvBytes
    )

    fun createComputePipeline(
        pipelineId: Long,
        shaderId: Long,
        bindingCount: Int = 0,
        pushConstantSizeBytes: Int = 0,
        entryPoint: String = "main"
    ): GpuCommandEncoder = appendCommand(
        op = GpuCommandOp.CREATE_COMPUTE_PIPELINE,
        resourceId = pipelineId,
        secondaryId = shaderId,
        arg0 = bindingCount,
        arg1 = pushConstantSizeBytes,
        label = entryPoint
    )

    fun presentSurfaceBytes(
        surfaceId: Long,
        frameBytes: ByteArray,
        width: Int,
        height: Int,
        strideBytes: Int = width * 4
    ): GpuCommandEncoder {
        require(width > 0 && height > 0) { "Surface dimensions must be positive (${width}x$height)" }
        require(strideBytes >= width * 4) {
            "Surface strideBytes ($strideBytes) must be >= width * 4 (${width * 4})"
        }
        return appendCommand(
            op = GpuCommandOp.PRESENT_SURFACE_BYTES,
            resourceId = surfaceId,
            arg0 = width,
            arg1 = height,
            arg2 = strideBytes,
            arg3 = frameBytes.size,
            payload = frameBytes
        )
    }

    fun computeBind(
        pipelineId: Long,
        storageBufferBindings: Map<Int, Long>
    ): GpuCommandEncoder {
        val sorted = storageBufferBindings.entries.sortedBy { it.key }
        val payload = ByteArray(sorted.size * 12)
        var off = 0
        for ((binding, bufferId) in sorted) {
            writeIntLE(payload, off, binding)
            writeLongLE(payload, off + 4, bufferId)
            off += 12
        }
        return appendCommand(
            op = GpuCommandOp.COMPUTE_BIND,
            resourceId = pipelineId,
            arg0 = sorted.size,
            payload = payload
        )
    }

    fun computePushConstants(offsetBytes: Int = 0, data: ByteArray): GpuCommandEncoder =
        appendCommand(
            op = GpuCommandOp.COMPUTE_PUSH_CONSTANTS,
            arg0 = offsetBytes,
            arg1 = data.size,
            payload = data
        )

    fun computeDispatch(groupX: Int, groupY: Int = 1, groupZ: Int = 1): GpuCommandEncoder =
        appendCommand(
            op = GpuCommandOp.COMPUTE_DISPATCH,
            arg0 = groupX,
            arg1 = groupY,
            arg2 = groupZ
        )

    fun memoryBarrier(scopeOrdinal: Int = 0): GpuCommandEncoder =
        appendCommand(
            op = GpuCommandOp.MEMORY_BARRIER,
            arg0 = scopeOrdinal
        )

    fun uploadTexturePlane(
        textureId: Long,
        planeIndex: Int,
        width: Int,
        height: Int,
        strideBytes: Int = width,
        planeBytes: ByteArray
    ): GpuCommandEncoder {
        require(planeIndex >= 0) { "Texture planeIndex must be non-negative (got $planeIndex)" }
        require(width > 0 && height > 0) { "Texture plane dimensions must be positive (${width}x$height)" }
        require(strideBytes >= width) { "Plane strideBytes ($strideBytes) must be >= width ($width)" }
        return appendCommand(
            op = GpuCommandOp.UPLOAD_TEXTURE_PLANE,
            resourceId = textureId,
            arg0 = planeIndex,
            arg1 = width,
            arg2 = height,
            arg3 = strideBytes,
            payload = planeBytes
        )
    }

    fun appendCommand(
        op: GpuCommandOp,
        flags: Int = 0,
        resourceId: Long = 0L,
        secondaryId: Long = 0L,
        arg0: Int = 0,
        arg1: Int = 0,
        arg2: Int = 0,
        arg3: Int = 0,
        label: String = "",
        payload: ByteArray = ByteArray(0)
    ): GpuCommandEncoder {
        val labelBytes = label.encodeToByteArray()
        val labelLen = labelBytes.size.coerceAtMost(0xFFFF)
        val recordSize = RECORD_FIXED_HEADER_BYTES + labelLen + payload.size
        ensureCapacity(writePos + recordSize)

        buffer[writePos] = (op.opcode and 0xFF).toByte()
        buffer[writePos + 1] = (flags and 0xFF).toByte()
        buffer[writePos + 2] = 0
        buffer[writePos + 3] = 0
        writeLongLE(buffer, writePos + 4, resourceId)
        writeLongLE(buffer, writePos + 12, secondaryId)
        writeIntLE(buffer, writePos + 20, arg0)
        writeIntLE(buffer, writePos + 24, arg1)
        writeIntLE(buffer, writePos + 28, arg2)
        writeIntLE(buffer, writePos + 32, arg3)
        buffer[writePos + 36] = (labelLen and 0xFF).toByte()
        buffer[writePos + 37] = ((labelLen ushr 8) and 0xFF).toByte()
        writeIntLE(buffer, writePos + 38, payload.size)
        var cursor = writePos + RECORD_FIXED_HEADER_BYTES
        if (labelLen > 0) {
            labelBytes.copyInto(buffer, cursor, 0, labelLen)
            cursor += labelLen
        }
        if (payload.isNotEmpty()) {
            payload.copyInto(buffer, cursor, 0, payload.size)
            cursor += payload.size
        }
        writePos = cursor
        commandCount++
        writeIntLE(buffer, 8, commandCount)
        writeIntLE(buffer, 12, writePos)
        return this
    }

    fun toByteArray(): ByteArray {
        writeHeader()
        return buffer.copyOf(writePos)
    }

    private fun writeHeader() {
        writeIntLE(buffer, 0, MAGIC)
        writeIntLE(buffer, 4, FORMAT_VERSION)
        writeIntLE(buffer, 8, commandCount)
        writeIntLE(buffer, 12, writePos)
    }

    private fun ensureCapacity(needed: Int) {
        if (needed <= buffer.size) return
        var nextCap = buffer.size * 2
        while (nextCap < needed) {
            nextCap *= 2
        }
        buffer = buffer.copyOf(nextCap)
    }

    companion object {
        const val MAGIC: Int = 0x444D4347 // "GCMD" little-endian
        const val FORMAT_VERSION: Int = 1
        private const val HEADER_SIZE_BYTES: Int = 16
        private const val RECORD_FIXED_HEADER_BYTES: Int = 42

        fun decodeBatch(bytes: ByteArray): List<GpuDecodedCommand> {
            if (bytes.size < HEADER_SIZE_BYTES) {
                throw IllegalArgumentException("GPU command batch too short: ${bytes.size} bytes")
            }
            val magic = readIntLE(bytes, 0)
            val version = readIntLE(bytes, 4)
            val count = readIntLE(bytes, 8)
            val declaredSize = readIntLE(bytes, 12)
            if (magic != MAGIC || version != FORMAT_VERSION) {
                throw IllegalArgumentException("Invalid GPU command batch header: magic=$magic version=$version")
            }
            if (count < 0 || declaredSize < HEADER_SIZE_BYTES || declaredSize > bytes.size) {
                throw IllegalArgumentException("Corrupt GPU command batch size=$declaredSize count=$count actual=${bytes.size}")
            }

            val commands = ArrayList<GpuDecodedCommand>(count)
            var cursor = HEADER_SIZE_BYTES
            for (i in 0 until count) {
                if (cursor + RECORD_FIXED_HEADER_BYTES > declaredSize) {
                    throw IllegalArgumentException("Truncated GPU command record at index $i")
                }
                val opcode = bytes[cursor].toInt() and 0xFF
                val flags = bytes[cursor + 1].toInt() and 0xFF
                val op = GpuCommandOp.fromOpcode(opcode)
                    ?: throw IllegalArgumentException("Unknown GPU command opcode 0x${opcode.toString(16)} at index $i")
                val resourceId = readLongLE(bytes, cursor + 4)
                val secondaryId = readLongLE(bytes, cursor + 12)
                val arg0 = readIntLE(bytes, cursor + 20)
                val arg1 = readIntLE(bytes, cursor + 24)
                val arg2 = readIntLE(bytes, cursor + 28)
                val arg3 = readIntLE(bytes, cursor + 32)
                val labelLen = (bytes[cursor + 36].toInt() and 0xFF) or
                    ((bytes[cursor + 37].toInt() and 0xFF) shl 8)
                val payloadLen = readIntLE(bytes, cursor + 38)
                cursor += RECORD_FIXED_HEADER_BYTES
                if (labelLen < 0 || payloadLen < 0 || cursor + labelLen + payloadLen > declaredSize) {
                    throw IllegalArgumentException("Invalid label/payload bounds at command index $i")
                }
                val label = if (labelLen > 0) {
                    bytes.decodeToString(cursor, cursor + labelLen)
                } else {
                    ""
                }
                cursor += labelLen
                val payload = if (payloadLen > 0) {
                    bytes.copyOfRange(cursor, cursor + payloadLen)
                } else {
                    ByteArray(0)
                }
                cursor += payloadLen
                commands.add(
                    GpuDecodedCommand(
                        op = op,
                        flags = flags,
                        resourceId = resourceId,
                        secondaryId = secondaryId,
                        arg0 = arg0,
                        arg1 = arg1,
                        arg2 = arg2,
                        arg3 = arg3,
                        label = label,
                        payload = payload
                    )
                )
            }
            return commands
        }

        fun decodeBindings(payload: ByteArray): Map<Int, Long> {
            val count = payload.size / 12
            val out = LinkedHashMap<Int, Long>(count)
            for (i in 0 until count) {
                val off = i * 12
                val binding = readIntLE(payload, off)
                val bufId = readLongLE(payload, off + 4)
                out[binding] = bufId
            }
            return out
        }

        fun readIntLE(bytes: ByteArray, offset: Int): Int =
            (bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 3].toInt() and 0xFF) shl 24)

        fun writeIntLE(bytes: ByteArray, offset: Int, value: Int) {
            bytes[offset] = (value and 0xFF).toByte()
            bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
            bytes[offset + 2] = ((value ushr 16) and 0xFF).toByte()
            bytes[offset + 3] = ((value ushr 24) and 0xFF).toByte()
        }

        fun readLongLE(bytes: ByteArray, offset: Int): Long {
            var v = 0L
            for (i in 0 until 8) {
                v = v or ((bytes[offset + i].toLong() and 0xFFL) shl (i * 8))
            }
            return v
        }

        fun writeLongLE(bytes: ByteArray, offset: Int, value: Long) {
            for (i in 0 until 8) {
                bytes[offset + i] = ((value ushr (i * 8)) and 0xFFL).toByte()
            }
        }
    }
}
