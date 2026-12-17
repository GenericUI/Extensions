package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CancellationException

@JestSuite
val gpuContextNamespaceIsolationSuite: JestSuiteNode = jestSuite("GpuContextNamespaceIsolationTest") {

    it("isolates buffers, surfaces, and contexts strictly by clientId across Tab A and Tab B", timeoutMs = 15_000L) {
        val manager = GpuProcessManager(
            transportFactory = { InMemoryGpuProcessTransport() },
            forceSoftwareForEngine = true,
            useInMemorySurfaces = true
        )
        try {
            val tabA = manager.attachClient("tab-a")
            val tabB = manager.attachClient("tab-b")

            // Tab A creates bufferId=1 and writes secret payload
            val encA = GpuCommandEncoder()
                .createBuffer(bufferId = 1L, sizeBytes = 16)
                .updateBuffer(bufferId = 1L, offsetBytes = 0, data = byteArrayOf(11, 22, 33, 44))
            expect(tabA.submitCommandBatch(encA)).toEqual(2)

            // Tab B creates its own bufferId=1 with distinct payload
            val encB = GpuCommandEncoder()
                .createBuffer(bufferId = 1L, sizeBytes = 16)
                .updateBuffer(bufferId = 1L, offsetBytes = 0, data = byteArrayOf(99, 88, 77, 66))
            expect(tabB.submitCommandBatch(encB)).toEqual(2)

            val readA = tabA.readBuffer(bufferId = 1L, offsetBytes = 0L, byteLength = 4)
            val readB = tabB.readBuffer(bufferId = 1L, offsetBytes = 0L, byteLength = 4)
            expect(readA.toList()).toEqual(listOf<Byte>(11, 22, 33, 44))
            expect(readB.toList()).toEqual(listOf<Byte>(99, 88, 77, 66))

            // Tab A creates bufferId=777; Tab B cannot read or mutate bufferId=777
            tabA.submitCommandBatch(GpuCommandEncoder().createBuffer(bufferId = 777L, sizeBytes = 8))
            var crossTabReadError: String? = null
            try {
                tabB.readBuffer(bufferId = 777L, offsetBytes = 0L, byteLength = 4)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Exception) {
                crossTabReadError = t.message
            }
            expect(crossTabReadError).toBeNotNull()
            expect(crossTabReadError!!.contains("tab-b")).toBe(true)

            var crossTabUpdateError: String? = null
            try {
                tabB.submitCommandBatch(
                    GpuCommandEncoder().updateBuffer(bufferId = 777L, offsetBytes = 0, data = byteArrayOf(1, 2, 3, 4))
                )
            } catch (e: CancellationException) {
                throw e
            } catch (t: Exception) {
                crossTabUpdateError = t.message
            }
            expect(crossTabUpdateError).toBeNotNull()

            // Tab A allocates surfaceId=500; Tab B cannot present to surfaceId=500
            val surfA = tabA.allocSurface(width = 8, height = 8, surfaceId = 500L)
            expect(surfA.clientId).toEqual("tab-a")

            var crossTabPresentError: String? = null
            try {
                tabB.presentSurface(surfaceId = 500L, pixels = ByteArray(8 * 8 * 4))
            } catch (e: CancellationException) {
                throw e
            } catch (t: Exception) {
                crossTabPresentError = t.message
            }
            expect(crossTabPresentError).toBeNotNull()

            // Destroying Tab A context leaves Tab B buffer intact
            tabA.destroyContext()
            val readBAfterTabADestroy = tabB.readBuffer(bufferId = 1L, offsetBytes = 0L, byteLength = 4)
            expect(readBAfterTabADestroy.toList()).toEqual(listOf<Byte>(99, 88, 77, 66))
        } finally {
            manager.shutdown()
        }
    }
}
