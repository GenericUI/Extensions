package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val gpuCommandEncoderSuite: JestSuiteNode = jestSuite("GpuCommandEncoderTest") {

    it("encodes and decodes all 14 GpuCommandOp records in little-endian batch", timeoutMs = 15_000L) {
        val encoder = GpuCommandEncoder()
        encoder
            .createBuffer(bufferId = 10L, sizeBytes = 256, usageMask = 0x15)
            .updateBuffer(bufferId = 10L, offsetBytes = 8, data = byteArrayOf(1, 2, 3, 4))
            .destroyBuffer(bufferId = 10L)
            .createTexture(textureId = 20L, width = 64, height = 32, formatOrdinal = 1, usageMask = 0x03)
            .uploadTexture(textureId = 20L, width = 2, height = 2, rgbaBytes = ByteArray(16) { it.toByte() })
            .destroyTexture(textureId = 20L)
            .createShaderSpirv(shaderId = 30L, spirvBytes = byteArrayOf(0x03, 0x02, 0x23, 0x07), label = "axpy.spv")
            .createComputePipeline(pipelineId = 40L, shaderId = 30L, bindingCount = 3, pushConstantSizeBytes = 8, entryPoint = "main")
            .presentSurfaceBytes(surfaceId = 50L, frameBytes = byteArrayOf(9, 8, 7, 6), width = 100, height = 80, strideBytes = 400)
            .computeBind(pipelineId = 40L, storageBufferBindings = mapOf(0 to 101L, 1 to 102L, 2 to 103L))
            .computePushConstants(offsetBytes = 0, data = byteArrayOf(0x00, 0x00, 0x00, 0x40))
            .computeDispatch(groupX = 16, groupY = 2, groupZ = 1)
            .memoryBarrier(scopeOrdinal = 2)
            .uploadTexturePlane(textureId = 60L, planeIndex = 1, width = 128, height = 64, strideBytes = 128, planeBytes = byteArrayOf(16, 32, 48))

        expect(encoder.commandCount).toEqual(14)

        val encoded = encoder.toByteArray()
        expect(GpuCommandEncoder.readIntLE(encoded, 0)).toEqual(GpuCommandEncoder.MAGIC)
        expect(GpuCommandEncoder.readIntLE(encoded, 4)).toEqual(GpuCommandEncoder.FORMAT_VERSION)

        val decoded = GpuCommandEncoder.decodeBatch(encoded)
        expect(decoded.size).toEqual(14)
        expect(decoded[0].op).toEqual(GpuCommandOp.CREATE_BUFFER)
        expect(decoded[0].resourceId).toEqual(10L)
        expect(decoded[0].arg0).toEqual(256)

        expect(decoded[1].op).toEqual(GpuCommandOp.UPDATE_BUFFER)
        expect(decoded[1].arg0).toEqual(8)
        expect(decoded[1].payload.toList()).toEqual(listOf<Byte>(1, 2, 3, 4))

        expect(decoded[6].op).toEqual(GpuCommandOp.CREATE_SHADER_SPIRV)
        expect(decoded[6].label).toEqual("axpy.spv")
        expect(decoded[6].payload.toList()).toEqual(listOf<Byte>(0x03, 0x02, 0x23, 0x07))

        expect(decoded[7].op).toEqual(GpuCommandOp.CREATE_COMPUTE_PIPELINE)
        expect(decoded[7].secondaryId).toEqual(30L)
        expect(decoded[7].label).toEqual("main")

        expect(decoded[8].op).toEqual(GpuCommandOp.PRESENT_SURFACE_BYTES)
        expect(decoded[8].resourceId).toEqual(50L)
        expect(decoded[8].arg0).toEqual(100)
        expect(decoded[8].arg1).toEqual(80)
        expect(decoded[8].arg2).toEqual(400)
        expect(decoded[8].arg3).toEqual(4)

        expect(decoded[9].op).toEqual(GpuCommandOp.COMPUTE_BIND)
        expect(GpuCommandEncoder.decodeBindings(decoded[9].payload)).toEqual(mapOf(0 to 101L, 1 to 102L, 2 to 103L))

        expect(decoded[11].op).toEqual(GpuCommandOp.COMPUTE_DISPATCH)
        expect(decoded[11].arg0).toEqual(16)
        expect(decoded[11].arg1).toEqual(2)
        expect(decoded[11].arg2).toEqual(1)

        expect(decoded[13].op).toEqual(GpuCommandOp.UPLOAD_TEXTURE_PLANE)
        expect(decoded[13].resourceId).toEqual(60L)
        expect(decoded[13].arg0).toEqual(1)
        expect(decoded[13].arg1).toEqual(128)
        expect(decoded[13].arg2).toEqual(64)
        expect(decoded[13].arg3).toEqual(128)
        expect(decoded[13].payload.toList()).toEqual(listOf<Byte>(16, 32, 48))
    }
}
