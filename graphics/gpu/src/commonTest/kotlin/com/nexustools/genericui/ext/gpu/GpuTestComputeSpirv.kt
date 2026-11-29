package com.nexustools.genericui.ext.gpu

import kotlin.math.abs

/**
 * Shared SPIR-V 1.0 compute kernel and little-endian test helpers for hardware and software Vulkan compute suites.
 *
 * Kernel semantics (`local_size_x = 64`):
 * `outData[i] = a[i] * scale + b[i]` for `i < count`, with bindings 0 (`a`), 1 (`b`), 2 (`outData`)
 * and 8-byte push constants `{ float scale; uint count; }`.
 */
object GpuTestComputeSpirv {
    const val AXPY_GLSL: String = """
        #version 450
        layout(local_size_x = 64) in;
        layout(std430, set = 0, binding = 0) readonly buffer A { float a[]; };
        layout(std430, set = 0, binding = 1) readonly buffer B { float b[]; };
        layout(std430, set = 0, binding = 2) buffer Out { float outData[]; };
        layout(push_constant) uniform Params { float scale; uint count; };
        void main() {
            uint i = gl_GlobalInvocationID.x;
            if (i < count) outData[i] = a[i] * scale + b[i];
        }
    """

    private val axpyWords: IntArray = intArrayOf(
        // SPIR-V 1.0 Header
        0x07230203,
        0x00010000,
        0x00080000,
        46,
        0,
        // OpCapability Shader
        (2 shl 16) or 17, 1,
        // OpMemoryModel Logical GLSL450
        (3 shl 16) or 14, 0, 1,
        // OpEntryPoint GLCompute %4 "main" %19
        (6 shl 16) or 15, 5, 4, 0x6e69616d, 0x00000000, 19,
        // OpExecutionMode %4 LocalSize 64 1 1
        (6 shl 16) or 16, 4, 17, 64, 1, 1,
        // Annotations
        (4 shl 16) or 71, 19, 11, 28,
        (4 shl 16) or 71, 8, 6, 4,
        (5 shl 16) or 72, 9, 0, 35, 0,
        (4 shl 16) or 72, 9, 0, 24,
        (3 shl 16) or 71, 9, 3,
        (5 shl 16) or 72, 10, 0, 35, 0,
        (3 shl 16) or 71, 10, 3,
        (4 shl 16) or 71, 12, 34, 0,
        (4 shl 16) or 71, 12, 33, 0,
        (4 shl 16) or 71, 13, 34, 0,
        (4 shl 16) or 71, 13, 33, 1,
        (4 shl 16) or 71, 14, 34, 0,
        (4 shl 16) or 71, 14, 33, 2,
        (5 shl 16) or 72, 15, 0, 35, 0,
        (5 shl 16) or 72, 15, 1, 35, 4,
        (3 shl 16) or 71, 15, 2,
        // Types, Constants, Global Variables
        (2 shl 16) or 19, 1,
        (3 shl 16) or 33, 2, 1,
        (4 shl 16) or 21, 3, 32, 0,
        (4 shl 16) or 21, 5, 32, 1,
        (3 shl 16) or 22, 6, 32,
        (4 shl 16) or 23, 7, 3, 3,
        (3 shl 16) or 29, 8, 6,
        (3 shl 16) or 30, 9, 8,
        (3 shl 16) or 30, 10, 8,
        (4 shl 16) or 32, 11, 2, 9,
        (4 shl 16) or 32, 20, 2, 10,
        (4 shl 16) or 32, 21, 2, 6,
        (4 shl 16) or 30, 15, 6, 3,
        (4 shl 16) or 32, 16, 9, 15,
        (4 shl 16) or 32, 22, 9, 6,
        (4 shl 16) or 32, 23, 9, 3,
        (4 shl 16) or 32, 17, 1, 7,
        (4 shl 16) or 32, 18, 1, 3,
        (2 shl 16) or 20, 24,
        (4 shl 16) or 43, 5, 25, 0,
        (4 shl 16) or 43, 5, 26, 1,
        (4 shl 16) or 43, 3, 27, 0,
        (4 shl 16) or 59, 11, 12, 2,
        (4 shl 16) or 59, 11, 13, 2,
        (4 shl 16) or 59, 20, 14, 2,
        (4 shl 16) or 59, 16, 28, 9,
        (4 shl 16) or 59, 17, 19, 1,
        // Function %4
        (5 shl 16) or 54, 1, 4, 0, 2,
        (2 shl 16) or 248, 29,
        (5 shl 16) or 65, 18, 30, 19, 27,
        (4 shl 16) or 61, 3, 31, 30,
        (5 shl 16) or 65, 23, 32, 28, 26,
        (4 shl 16) or 61, 3, 33, 32,
        (5 shl 16) or 176, 24, 34, 31, 33,
        (3 shl 16) or 247, 36, 0,
        (4 shl 16) or 250, 34, 35, 36,
        (2 shl 16) or 248, 35,
        (6 shl 16) or 65, 21, 37, 12, 25, 31,
        (4 shl 16) or 61, 6, 38, 37,
        (5 shl 16) or 65, 22, 39, 28, 25,
        (4 shl 16) or 61, 6, 40, 39,
        (5 shl 16) or 133, 6, 41, 38, 40,
        (6 shl 16) or 65, 21, 42, 13, 25, 31,
        (4 shl 16) or 61, 6, 43, 42,
        (5 shl 16) or 129, 6, 44, 41, 43,
        (6 shl 16) or 65, 21, 45, 14, 25, 31,
        (3 shl 16) or 62, 45, 44,
        (2 shl 16) or 249, 36,
        (2 shl 16) or 248, 36,
        (1 shl 16) or 253,
        (1 shl 16) or 56
    )

    val AXPY_SPIRV: ByteArray by lazy {
        val out = ByteArray(axpyWords.size * 4)
        for (i in axpyWords.indices) {
            val w = axpyWords[i]
            val o = i * 4
            out[o] = (w and 0xFF).toByte()
            out[o + 1] = ((w ushr 8) and 0xFF).toByte()
            out[o + 2] = ((w ushr 16) and 0xFF).toByte()
            out[o + 3] = ((w ushr 24) and 0xFF).toByte()
        }
        out
    }

    fun axpyPushConstants(scale: Float, count: Int): ByteArray {
        val out = ByteArray(8)
        val sBits = scale.toRawBits()
        out[0] = (sBits and 0xFF).toByte()
        out[1] = ((sBits ushr 8) and 0xFF).toByte()
        out[2] = ((sBits ushr 16) and 0xFF).toByte()
        out[3] = ((sBits ushr 24) and 0xFF).toByte()
        out[4] = (count and 0xFF).toByte()
        out[5] = ((count ushr 8) and 0xFF).toByte()
        out[6] = ((count ushr 16) and 0xFF).toByte()
        out[7] = ((count ushr 24) and 0xFF).toByte()
        return out
    }

    fun assertNear(actual: Float, expected: Float, tolerance: Float = 1e-4f, index: Int = -1) {
        if (abs(actual - expected) > tolerance) {
            throw AssertionError("Mismatch at index $index: expected $expected +/- $tolerance, got $actual")
        }
    }
}
