package com.nexustools.genericui.ext.gpuprocess

import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Lock-free double/triple-buffered shared pixel surface ring with a 64-byte header (`GUSH` v1).
 *
 * 64-byte header layout:
 * - `[0..3]`: magic (`0x48535547`, `"GUSH"`)
 * - `[4..7]`: version (`1`)
 * - `[8..11]`: width
 * - `[12..15]`: height
 * - `[16..19]`: strideBytes
 * - `[20..23]`: pixelFormat
 * - `[24..27]`: slotCount (`2` or `3`)
 * - `[28..31]`: frontSlotIndex (`0 until slotCount`)
 * - `[32..39]`: frontFrameSeq (`Long`)
 * - `[40..43]`: dirtyRectCount (`0..16`)
 * - `[44..47]`: reserved (`0`)
 * - `[48..55]`: epochId (`Long`)
 * - `[56..63]`: reserved (`0L`)
 */
@OptIn(ExperimentalAtomicApi::class)
class GpuSharedSurfaceRing private constructor(
    private val backing: GpuSharedMemoryBacking,
    val width: Int,
    val height: Int,
    val strideBytes: Int,
    val pixelFormat: Int,
    val slotCount: Int,
    private val unlinkOnClose: Boolean
) {
    private val closedFlag = AtomicBoolean(false)

    val name: String
        get() = backing.name

    val sharedHandleMode: GpuSharedHandleMode
        get() = backing.sharedHandleMode

    val osHandleToken: String
        get() = backing.osHandleToken

    val isClosed: Boolean
        get() = closedFlag.load() || backing.isClosed

    val slotByteSize: Int = strideBytes * height

    fun readHeader(): GpuSurfaceRingHeader {
        check(!isClosed) { "GpuSharedSurfaceRing '$name' is closed." }
        backing.memoryBarrier()
        return GpuSurfaceRingHeader(
            magic = backing.readInt32Volatile(OFF_MAGIC),
            version = backing.readInt32Volatile(OFF_VERSION),
            width = backing.readInt32Volatile(OFF_WIDTH),
            height = backing.readInt32Volatile(OFF_HEIGHT),
            strideBytes = backing.readInt32Volatile(OFF_STRIDE),
            pixelFormat = backing.readInt32Volatile(OFF_PIXEL_FORMAT),
            slotCount = backing.readInt32Volatile(OFF_SLOT_COUNT),
            frontSlotIndex = backing.readInt32Volatile(OFF_FRONT_SLOT),
            frontFrameSeq = backing.readInt64Volatile(OFF_FRONT_SEQ),
            dirtyRectCount = backing.readInt32Volatile(OFF_DIRTY_COUNT),
            epochId = backing.readInt64Volatile(OFF_EPOCH_ID)
        )
    }

    fun acquireBackSlotIndex(): Int {
        check(!isClosed) { "GpuSharedSurfaceRing '$name' is closed." }
        backing.memoryBarrier()
        val front = backing.readInt32Volatile(OFF_FRONT_SLOT).coerceIn(0, slotCount - 1)
        return (front + 1) % slotCount
    }

    fun writeBackSlotAndPresent(
        pixels: ByteArray,
        dirtyRects: List<GpuDirtyRect> = emptyList(),
        epochId: Long? = null
    ): Long {
        check(!isClosed) { "GpuSharedSurfaceRing '$name' is closed." }
        backing.memoryBarrier()
        val currentFront = backing.readInt32Volatile(OFF_FRONT_SLOT).coerceIn(0, slotCount - 1)
        val currentSeq = backing.readInt64Volatile(OFF_FRONT_SEQ)
        val backSlot = (currentFront + 1) % slotCount
        val slotOffset = PIXELS_OFFSET_BYTES + backSlot * slotByteSize
        val copyLen = minOf(pixels.size, slotByteSize)
        if (copyLen > 0) {
            backing.writeBytes(slotOffset, pixels, 0, copyLen)
        }

        val clampedDirtyCount = dirtyRects.size.coerceAtMost(MAX_DIRTY_RECTS)
        for (i in 0 until clampedDirtyCount) {
            val rect = dirtyRects[i]
            val rectOff = DIRTY_RECTS_OFFSET_BYTES + i * 16
            backing.writeInt32Volatile(rectOff, rect.x)
            backing.writeInt32Volatile(rectOff + 4, rect.y)
            backing.writeInt32Volatile(rectOff + 8, rect.width)
            backing.writeInt32Volatile(rectOff + 12, rect.height)
        }

        val nextSeq = currentSeq + 1L
        backing.memoryBarrier()
        if (epochId != null) {
            backing.writeInt64Volatile(OFF_EPOCH_ID, epochId)
        }
        backing.writeInt32Volatile(OFF_DIRTY_COUNT, clampedDirtyCount)
        backing.writeInt32Volatile(OFF_FRONT_SLOT, backSlot)
        backing.writeInt64Volatile(OFF_FRONT_SEQ, nextSeq)
        backing.memoryBarrier()
        return nextSeq
    }

    fun readFrontFrame(): GpuFrontFrameSnapshot? {
        if (isClosed) return null
        for (attempt in 0 until 4) {
            backing.memoryBarrier()
            val seqBefore = backing.readInt64Volatile(OFF_FRONT_SEQ)
            val frontSlot = backing.readInt32Volatile(OFF_FRONT_SLOT).coerceIn(0, slotCount - 1)
            val dirtyCount = backing.readInt32Volatile(OFF_DIRTY_COUNT).coerceIn(0, MAX_DIRTY_RECTS)
            val epoch = backing.readInt64Volatile(OFF_EPOCH_ID)

            val rects = ArrayList<GpuDirtyRect>(dirtyCount)
            for (i in 0 until dirtyCount) {
                val rectOff = DIRTY_RECTS_OFFSET_BYTES + i * 16
                rects.add(
                    GpuDirtyRect(
                        x = backing.readInt32Volatile(rectOff),
                        y = backing.readInt32Volatile(rectOff + 4),
                        width = backing.readInt32Volatile(rectOff + 8),
                        height = backing.readInt32Volatile(rectOff + 12)
                    )
                )
            }

            val pixels = ByteArray(slotByteSize)
            val slotOffset = PIXELS_OFFSET_BYTES + frontSlot * slotByteSize
            backing.readBytes(slotOffset, pixels, 0, slotByteSize)

            backing.memoryBarrier()
            val seqAfter = backing.readInt64Volatile(OFF_FRONT_SEQ)
            if (seqBefore == seqAfter) {
                return GpuFrontFrameSnapshot(
                    frameSeq = seqAfter,
                    width = width,
                    height = height,
                    strideBytes = strideBytes,
                    pixelFormat = pixelFormat,
                    epochId = epoch,
                    dirtyRects = rects,
                    pixels = pixels
                )
            }
        }
        return null
    }

    fun close() {
        if (closedFlag.compareAndSet(false, true)) {
            backing.close(unlinkOnClose = unlinkOnClose)
        }
    }

    companion object {
        const val HEADER_SIZE_BYTES: Int = 64
        const val MAGIC: Int = 0x48535547 // "GUSH" little-endian
        const val VERSION: Int = 1
        const val MAX_DIRTY_RECTS: Int = 16
        const val DIRTY_RECTS_OFFSET_BYTES: Int = HEADER_SIZE_BYTES
        const val PIXELS_OFFSET_BYTES: Int = HEADER_SIZE_BYTES + MAX_DIRTY_RECTS * 16

        private const val OFF_MAGIC: Int = 0
        private const val OFF_VERSION: Int = 4
        private const val OFF_WIDTH: Int = 8
        private const val OFF_HEIGHT: Int = 12
        private const val OFF_STRIDE: Int = 16
        private const val OFF_PIXEL_FORMAT: Int = 20
        private const val OFF_SLOT_COUNT: Int = 24
        private const val OFF_FRONT_SLOT: Int = 28
        private const val OFF_FRONT_SEQ: Int = 32
        private const val OFF_DIRTY_COUNT: Int = 40
        private const val OFF_RESERVED_44: Int = 44
        private const val OFF_EPOCH_ID: Int = 48
        private const val OFF_RESERVED_56: Int = 56

        fun computeTotalBytes(strideBytes: Int, height: Int, slotCount: Int): Int {
            val safeSlots = slotCount.coerceIn(2, 3)
            val safeStride = strideBytes.coerceAtLeast(4)
            val safeHeight = height.coerceAtLeast(1)
            return PIXELS_OFFSET_BYTES + safeStride * safeHeight * safeSlots
        }

        fun create(
            name: String,
            width: Int,
            height: Int,
            strideBytes: Int = width * 4,
            pixelFormat: Int = GpuSharedSurfaceDescriptor.PIXEL_FORMAT_RGBA8888,
            slotCount: Int = 2,
            epochId: Long = 1L,
            inMemoryOnly: Boolean = false,
            unlinkOnClose: Boolean = true
        ): GpuSharedSurfaceRing {
            val safeWidth = width.coerceAtLeast(1)
            val safeHeight = height.coerceAtLeast(1)
            val safeStride = strideBytes.coerceAtLeast(safeWidth * 4)
            val safeSlots = slotCount.coerceIn(2, 3)
            val totalBytes = computeTotalBytes(safeStride, safeHeight, safeSlots)
            val backing = if (inMemoryOnly) {
                InMemoryGpuSharedMemoryBacking.createOrReplace(name, totalBytes)
            } else {
                GpuPlatformSurfaceBridge.createSharedMemoryBacking(name, totalBytes)
            }
            return initializeBacking(
                backing = backing,
                width = safeWidth,
                height = safeHeight,
                strideBytes = safeStride,
                pixelFormat = pixelFormat,
                slotCount = safeSlots,
                epochId = epochId,
                unlinkOnClose = unlinkOnClose
            )
        }

        fun createInMemory(
            name: String,
            width: Int,
            height: Int,
            strideBytes: Int = width * 4,
            pixelFormat: Int = GpuSharedSurfaceDescriptor.PIXEL_FORMAT_RGBA8888,
            slotCount: Int = 2,
            epochId: Long = 1L
        ): GpuSharedSurfaceRing = create(
            name = name,
            width = width,
            height = height,
            strideBytes = strideBytes,
            pixelFormat = pixelFormat,
            slotCount = slotCount,
            epochId = epochId,
            inMemoryOnly = true,
            unlinkOnClose = true
        )

        fun open(descriptor: GpuSharedSurfaceDescriptor): GpuSharedSurfaceRing? {
            val totalBytes = descriptor.totalRingBytes
            val backing = if (descriptor.sharedHandleMode == GpuSharedHandleMode.IN_MEMORY) {
                InMemoryGpuSharedMemoryBacking.openExisting(descriptor.shmName)
            } else {
                GpuPlatformSurfaceBridge.openSharedMemoryBacking(descriptor.shmName, totalBytes)
                    ?: InMemoryGpuSharedMemoryBacking.openExisting(descriptor.shmName)
            } ?: return null
            return validateAndWrap(backing)
        }

        private fun initializeBacking(
            backing: GpuSharedMemoryBacking,
            width: Int,
            height: Int,
            strideBytes: Int,
            pixelFormat: Int,
            slotCount: Int,
            epochId: Long,
            unlinkOnClose: Boolean
        ): GpuSharedSurfaceRing {
            backing.writeInt32Volatile(OFF_MAGIC, 0)
            backing.writeInt32Volatile(OFF_VERSION, VERSION)
            backing.writeInt32Volatile(OFF_WIDTH, width)
            backing.writeInt32Volatile(OFF_HEIGHT, height)
            backing.writeInt32Volatile(OFF_STRIDE, strideBytes)
            backing.writeInt32Volatile(OFF_PIXEL_FORMAT, pixelFormat)
            backing.writeInt32Volatile(OFF_SLOT_COUNT, slotCount)
            backing.writeInt32Volatile(OFF_FRONT_SLOT, 0)
            backing.writeInt64Volatile(OFF_FRONT_SEQ, 0L)
            backing.writeInt32Volatile(OFF_DIRTY_COUNT, 0)
            backing.writeInt32Volatile(OFF_RESERVED_44, 0)
            backing.writeInt64Volatile(OFF_EPOCH_ID, epochId)
            backing.writeInt64Volatile(OFF_RESERVED_56, 0L)
            backing.memoryBarrier()
            backing.writeInt32Volatile(OFF_MAGIC, MAGIC)
            backing.memoryBarrier()
            return GpuSharedSurfaceRing(
                backing = backing,
                width = width,
                height = height,
                strideBytes = strideBytes,
                pixelFormat = pixelFormat,
                slotCount = slotCount,
                unlinkOnClose = unlinkOnClose
            )
        }

        private fun validateAndWrap(backing: GpuSharedMemoryBacking): GpuSharedSurfaceRing? {
            backing.memoryBarrier()
            val magic = backing.readInt32Volatile(OFF_MAGIC)
            val version = backing.readInt32Volatile(OFF_VERSION)
            if (magic != MAGIC || version != VERSION) {
                backing.close(unlinkOnClose = false)
                return null
            }
            val width = backing.readInt32Volatile(OFF_WIDTH)
            val height = backing.readInt32Volatile(OFF_HEIGHT)
            val stride = backing.readInt32Volatile(OFF_STRIDE)
            val format = backing.readInt32Volatile(OFF_PIXEL_FORMAT)
            val slots = backing.readInt32Volatile(OFF_SLOT_COUNT)
            if (width <= 0 || height <= 0 || stride < width * 4 || slots !in 2..3) {
                backing.close(unlinkOnClose = false)
                return null
            }
            return GpuSharedSurfaceRing(
                backing = backing,
                width = width,
                height = height,
                strideBytes = stride,
                pixelFormat = format,
                slotCount = slots,
                unlinkOnClose = false
            )
        }
    }
}
