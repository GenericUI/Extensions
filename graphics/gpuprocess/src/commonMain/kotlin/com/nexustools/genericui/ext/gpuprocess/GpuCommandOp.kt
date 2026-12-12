package com.nexustools.genericui.ext.gpuprocess

/**
 * Little-endian binary command stream opcodes encoded by [GpuCommandEncoder] and executed by
 * [GpuServiceEngine].
 */
enum class GpuCommandOp(val opcode: Int) {
    CREATE_BUFFER(0x01),
    UPDATE_BUFFER(0x02),
    DESTROY_BUFFER(0x03),
    CREATE_TEXTURE(0x04),
    UPLOAD_TEXTURE(0x05),
    DESTROY_TEXTURE(0x06),
    CREATE_SHADER_SPIRV(0x07),
    CREATE_COMPUTE_PIPELINE(0x08),
    PRESENT_SURFACE_BYTES(0x09),
    COMPUTE_BIND(0x0A),
    COMPUTE_PUSH_CONSTANTS(0x0B),
    COMPUTE_DISPATCH(0x0C),
    MEMORY_BARRIER(0x0D),
    UPLOAD_TEXTURE_PLANE(0x0E);

    companion object {
        fun fromOpcode(opcode: Int): GpuCommandOp? = entries.firstOrNull { it.opcode == opcode }
    }
}
