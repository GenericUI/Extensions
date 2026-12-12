package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val gpuSharedSurfaceRingSuite: JestSuiteNode = jestSuite("GpuSharedSurfaceRingTest") {

    it("writes 64-byte GUSH header and performs lock-free slot swapping with dirty rects", timeoutMs = 15_000L) {
        val ring = GpuSharedSurfaceRing.createInMemory(
            name = "test-ring-64",
            width = 4,
            height = 4,
            slotCount = 3,
            epochId = 7L
        )
        try {
            val initialHeader = ring.readHeader()
            expect(initialHeader.magic).toEqual(GpuSharedSurfaceRing.MAGIC)
            expect(initialHeader.version).toEqual(1)
            expect(initialHeader.width).toEqual(4)
            expect(initialHeader.height).toEqual(4)
            expect(initialHeader.strideBytes).toEqual(16)
            expect(initialHeader.slotCount).toEqual(3)
            expect(initialHeader.frontSlotIndex).toEqual(0)
            expect(initialHeader.frontFrameSeq).toEqual(0L)
            expect(initialHeader.epochId).toEqual(7L)

            expect(ring.acquireBackSlotIndex()).toEqual(1)
            val frame1Pixels = ByteArray(4 * 4 * 4) { 0x1A }
            val seq1 = ring.writeBackSlotAndPresent(
                pixels = frame1Pixels,
                dirtyRects = listOf(GpuDirtyRect(1, 2, 2, 2)),
                epochId = 7L
            )
            expect(seq1).toEqual(1L)
            expect(ring.readHeader().frontSlotIndex).toEqual(1)

            val snap1 = ring.readFrontFrame()
            expect(snap1).toBeNotNull()
            expect(snap1!!.frameSeq).toEqual(1L)
            expect(snap1.dirtyRects).toEqual(listOf(GpuDirtyRect(1, 2, 2, 2)))
            expect(snap1.pixels[0]).toEqual(0x1A.toByte())

            expect(ring.acquireBackSlotIndex()).toEqual(2)
            val frame2Pixels = ByteArray(4 * 4 * 4) { 0x2B }
            val seq2 = ring.writeBackSlotAndPresent(
                pixels = frame2Pixels,
                dirtyRects = listOf(GpuDirtyRect(0, 0, 4, 4)),
                epochId = 8L
            )
            expect(seq2).toEqual(2L)
            expect(ring.readHeader().frontSlotIndex).toEqual(2)

            val descriptor = GpuSharedSurfaceDescriptor(
                surfaceId = 1L,
                clientId = "tab-1",
                shmName = "test-ring-64",
                sharedHandleMode = GpuSharedHandleMode.IN_MEMORY,
                width = 4,
                height = 4,
                strideBytes = 16,
                slotCount = 3,
                epochId = 8L
            )
            val opened = GpuSharedSurfaceRing.open(descriptor)
            expect(opened).toBeNotNull()
            val snap2 = opened!!.readFrontFrame()
            expect(snap2).toBeNotNull()
            expect(snap2!!.frameSeq).toEqual(2L)
            expect(snap2.epochId).toEqual(8L)
            expect(snap2.pixels[15]).toEqual(0x2B.toByte())
            opened.close()
        } finally {
            ring.close()
        }
    }
}
