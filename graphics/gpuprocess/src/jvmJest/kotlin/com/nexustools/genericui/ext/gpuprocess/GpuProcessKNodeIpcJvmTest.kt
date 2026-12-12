package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val gpuProcessKNodeIpcJvmSuite: JestSuiteNode = jestSuite("GpuProcessKNodeIpcJvmTest") {

    it("communicates end-to-end over KNodeGpuProcessTransport and JVM MappedByteBuffer shared surface ring", timeoutMs = 15_000L) {
        val manager = GpuProcessManager(
            transportFactory = { KNodeGpuProcessTransport() },
            forceSoftwareForEngine = true,
            useInMemorySurfaces = false
        )
        try {
            val caps = manager.ensureStarted()
            expect(caps.sharedHandleMode).toEqual(GpuSharedHandleMode.SHM_RING)

            val client = manager.attachClient("jvm-knode-tab")
            expect(client.isAuthenticated).toBe(true)
            expect(client.ping()).toBe(true)

            val descriptor = client.allocSurface(width = 8, height = 8, slotCount = 2)
            expect(descriptor.sharedHandleMode).toEqual(GpuSharedHandleMode.SHM_RING)

            val pixels = ByteArray(8 * 8 * 4) { idx -> (idx and 0xFF).toByte() }
            val seq = client.presentSurface(descriptor.surfaceId, pixels, listOf(GpuDirtyRect(0, 0, 8, 8)))
            expect(seq).toEqual(1L)

            val ring = GpuSharedSurfaceRing.open(descriptor)
            expect(ring).toBeNotNull()
            try {
                val frame = ring!!.readFrontFrame()
                expect(frame).toBeNotNull()
                expect(frame!!.frameSeq).toEqual(1L)
                expect(frame.pixels[7]).toEqual(7.toByte())
            } finally {
                ring?.close()
            }
        } finally {
            manager.shutdown()
        }
    }
}
