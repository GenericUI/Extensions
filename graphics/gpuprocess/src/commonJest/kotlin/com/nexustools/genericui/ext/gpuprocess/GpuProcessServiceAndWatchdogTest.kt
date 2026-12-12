package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

private fun buildTestAxpySpirv(): ByteArray {
    val words = intArrayOf(
        0x07230203, 0x00010000, 0x00080000, 46, 0,
        (2 shl 16) or 17, 1,
        (3 shl 16) or 14, 0, 1,
        (6 shl 16) or 15, 5, 4, 0x6e69616d, 0x00000000, 19,
        (6 shl 16) or 16, 4, 17, 64, 1, 1,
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
    val out = ByteArray(words.size * 4)
    for (i in words.indices) {
        GpuCommandEncoder.writeIntLE(out, i * 4, words[i])
    }
    return out
}

private fun floatArrayToLeBytes(values: FloatArray): ByteArray {
    val out = ByteArray(values.size * 4)
    for (i in values.indices) {
        GpuCommandEncoder.writeIntLE(out, i * 4, values[i].toRawBits())
    }
    return out
}

@JestSuite
val gpuProcessServiceAndWatchdogSuite: JestSuiteNode = jestSuite("GpuProcessServiceAndWatchdogTest") {

    it("rejects unauthorized auth token and accepts valid 256-bit handshake", timeoutMs = 15_000L) {
        val manager = GpuProcessManager(
            transportFactory = { InMemoryGpuProcessTransport() },
            forceSoftwareForEngine = true,
            useInMemorySurfaces = true
        )
        try {
            manager.ensureStarted()
            expect(manager.authToken.length).toEqual(64)

            val rogue = GpuProcessClient("rogue-tab")
            val accepted = rogue.connect(
                transport = manager.activeTransport!!,
                endpointName = manager.resolvedEndpoint!!,
                authToken = "0".repeat(64)
            )
            expect(accepted).toBe(false)
            expect(rogue.isAuthenticated).toBe(false)
            expect(rogue.lastError.orEmpty().contains("UNAUTHORIZED")).toBe(true)
            rogue.close()

            val valid = manager.attachClient("trusted-tab")
            expect(valid.isAuthenticated).toBe(true)
            expect(valid.ping()).toBe(true)
        } finally {
            manager.shutdown()
        }
    }

    it("allocates surface, presents surface frames, runs compute readback, and reports telemetry", timeoutMs = 15_000L) {
        val manager = GpuProcessManager(
            transportFactory = { InMemoryGpuProcessTransport() },
            forceSoftwareForEngine = true,
            useInMemorySurfaces = true
        )
        try {
            val bridge = GpuProcessHostBridge(manager)
            val client = bridge.attachClient("host-tab-1")

            val surfaceDesc = client.allocSurface(width = 8, height = 8, slotCount = 2)
            expect(surfaceDesc.width).toEqual(8)
            expect(surfaceDesc.height).toEqual(8)

            val pixels = ByteArray(8 * 8 * 4) { idx -> if (idx % 4 == 3) 0xFF.toByte() else 0x55 }
            val seq = client.presentSurface(surfaceDesc.surfaceId, pixels, listOf(GpuDirtyRect(0, 0, 8, 8)))
            expect(seq).toEqual(1L)

            val importedFrame = bridge.readPresentedFrame(surfaceDesc)
            expect(importedFrame).toBeNotNull()
            expect(importedFrame!!.frameSeq).toEqual(1L)
            expect(importedFrame.pixels[0]).toEqual(0x55.toByte())
            expect(importedFrame.pixels[3]).toEqual(0xFF.toByte())

            val resizedDesc = client.resizeSurface(surfaceDesc.surfaceId, width = 16, height = 16)
            expect(resizedDesc.width).toEqual(16)
            expect(resizedDesc.height).toEqual(16)

            // Batched compute dispatch + buffer readback
            val count = 16
            val a = FloatArray(count) { i -> (i + 1).toFloat() }
            val b = FloatArray(count) { i -> i * 0.5f }
            val push = ByteArray(8)
            GpuCommandEncoder.writeIntLE(push, 0, 2.0f.toRawBits())
            GpuCommandEncoder.writeIntLE(push, 4, count)

            val batch = GpuCommandEncoder()
                .createBuffer(1L, count * 4)
                .createBuffer(2L, count * 4)
                .createBuffer(3L, count * 4)
                .updateBuffer(1L, 0, floatArrayToLeBytes(a))
                .updateBuffer(2L, 0, floatArrayToLeBytes(b))
                .createShaderSpirv(10L, buildTestAxpySpirv(), "axpy")
                .createComputePipeline(20L, 10L, bindingCount = 3, pushConstantSizeBytes = 8, entryPoint = "main")
                .computeBind(20L, mapOf(0 to 1L, 1 to 2L, 2 to 3L))
                .computePushConstants(0, push)
                .computeDispatch(1, 1, 1)
            expect(client.submitCommandBatch(batch)).toEqual(10)

            val outBytes = client.readBuffer(bufferId = 3L, offsetBytes = 0L, byteLength = count * 4)
            expect(outBytes.size).toEqual(count * 4)
            for (i in 0 until count) {
                val actual = Float.fromBits(GpuCommandEncoder.readIntLE(outBytes, i * 4))
                val expected = a[i] * 2.0f + b[i]
                expect(abs(actual - expected) < 1e-4f).toBe(true)
            }

            val telemetry = bridge.telemetrySnapshot()
            expect(telemetry.executionMode).toEqual(GpuExecutionMode.SOFTWARE)
            expect(telemetry.totalFramesPresented).toEqual(1L)
            expect(telemetry.activeClientCount).toEqual(1)
            expect(telemetry.activeSurfaceCount).toEqual(1)
        } finally {
            manager.shutdown()
        }
    }

    it("watchdog crash recovery increments epochId, fires onContextLost, escalates backend, and degrades to CPU fallback", timeoutMs = 15_000L) {
        var fakeClockMs = 1_000L
        val manager = GpuProcessManager(
            initialConfig = GpuProcessConfig(
                preferHardwareVulkan = true,
                allowAngleFallback = true,
                allowSoftwareFallback = true,
                maxCrashRestarts = 2,
                crashWindowMs = 30_000L
            ),
            transportFactory = { InMemoryGpuProcessTransport() },
            forceSoftwareForEngine = true,
            useInMemorySurfaces = true,
            nowMsProvider = { fakeClockMs }
        )
        try {
            val client = manager.attachClient("tab-recovery")
            val lostEvents = mutableListOf<GpuContextLostEvent>()
            client.onContextLost = { ev -> lostEvents.add(ev) }

            expect(manager.epochId).toEqual(1L)
            expect(manager.activeBackendKind).toEqual(GpuProcessBackendKind.VULKAN)

            // Crash 1: VULKAN -> ANGLE_GLES, epoch 1 -> 2
            fakeClockMs += 500L
            val ev1 = manager.simulateCrash("TDR timeout #1")
            expect(ev1.epochId).toEqual(2L)
            expect(ev1.backendKind).toEqual(GpuProcessBackendKind.ANGLE_GLES)
            expect(ev1.degradedToCpuFallback).toBe(false)
            expect(manager.restartCount).toEqual(1)
            expect(client.isAuthenticated).toBe(true)

            // Crash 2: ANGLE_GLES -> SWIFTSHADER, epoch 2 -> 3
            fakeClockMs += 500L
            val ev2 = manager.simulateCrash("TDR timeout #2")
            expect(ev2.epochId).toEqual(3L)
            expect(ev2.backendKind).toEqual(GpuProcessBackendKind.SWIFTSHADER)
            expect(ev2.degradedToCpuFallback).toBe(false)
            expect(manager.restartCount).toEqual(2)

            // Crash 3 (> maxCrashRestarts=2 in window): degrades cleanly to CPU_FALLBACK
            fakeClockMs += 500L
            val ev3 = manager.simulateCrash("Crash loop #3")
            expect(ev3.epochId).toEqual(4L)
            expect(ev3.backendKind).toEqual(GpuProcessBackendKind.CPU_FALLBACK)
            expect(ev3.degradedToCpuFallback).toBe(true)
            expect(manager.degradedToCpuFallback).toBe(true)
            expect(manager.activeExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)

            expect(lostEvents.size).toEqual(3)
            expect(lostEvents.map { it.epochId }).toEqual(listOf(2L, 3L, 4L))
        } finally {
            manager.shutdown()
        }
    }
}
