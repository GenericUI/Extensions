package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Process-local [GpuSharedMemoryBacking] backed by a byte array for deterministic unit tests and
 * sandboxed targets without OS shared memory.
 */
@OptIn(ExperimentalAtomicApi::class)
class InMemoryGpuSharedMemoryBacking(
    override val name: String,
    override val totalBytes: Int,
    override val sharedHandleMode: GpuSharedHandleMode = GpuSharedHandleMode.IN_MEMORY,
    override val osHandleToken: String = "in-memory:$name"
) : GpuSharedMemoryBacking {

    private val lock = KNodePlatformLock()
    private val data = ByteArray(totalBytes.coerceAtLeast(64))
    private val closedFlag = AtomicBoolean(false)
    private val fence = AtomicLong(0L)

    override val isClosed: Boolean
        get() = closedFlag.load()

    override fun readInt32Volatile(byteOffset: Int): Int = lock.withLock {
        check(!isClosed) { "Shared memory '$name' is closed." }
        GpuCommandEncoder.readIntLE(data, byteOffset)
    }

    override fun writeInt32Volatile(byteOffset: Int, value: Int) {
        lock.withLock {
            check(!isClosed) { "Shared memory '$name' is closed." }
            GpuCommandEncoder.writeIntLE(data, byteOffset, value)
        }
    }

    override fun readInt64Volatile(byteOffset: Int): Long = lock.withLock {
        check(!isClosed) { "Shared memory '$name' is closed." }
        GpuCommandEncoder.readLongLE(data, byteOffset)
    }

    override fun writeInt64Volatile(byteOffset: Int, value: Long) {
        lock.withLock {
            check(!isClosed) { "Shared memory '$name' is closed." }
            GpuCommandEncoder.writeLongLE(data, byteOffset, value)
        }
    }

    override fun memoryBarrier() {
        fence.fetchAndAdd(1L)
    }

    override fun readBytes(offset: Int, dst: ByteArray, dstOffset: Int, length: Int) {
        if (length <= 0) return
        lock.withLock {
            check(!isClosed) { "Shared memory '$name' is closed." }
            data.copyInto(dst, dstOffset, offset, offset + length)
        }
    }

    override fun writeBytes(offset: Int, src: ByteArray, srcOffset: Int, length: Int) {
        if (length <= 0) return
        lock.withLock {
            check(!isClosed) { "Shared memory '$name' is closed." }
            src.copyInto(data, offset, srcOffset, srcOffset + length)
        }
    }

    override fun close(unlinkOnClose: Boolean) {
        if (closedFlag.compareAndSet(false, true) && unlinkOnClose) {
            unregister(name)
        }
    }

    companion object {
        private val registryLock = KNodePlatformLock()
        private val registry = LinkedHashMap<String, InMemoryGpuSharedMemoryBacking>()

        fun createOrReplace(
            name: String,
            totalBytes: Int,
            sharedHandleMode: GpuSharedHandleMode = GpuSharedHandleMode.IN_MEMORY
        ): InMemoryGpuSharedMemoryBacking = registryLock.withLock {
            val backing = InMemoryGpuSharedMemoryBacking(
                name = name,
                totalBytes = totalBytes,
                sharedHandleMode = sharedHandleMode
            )
            registry[name] = backing
            backing
        }

        fun openExisting(name: String): InMemoryGpuSharedMemoryBacking? = registryLock.withLock {
            registry[name]?.takeIf { !it.isClosed }
        }

        fun unregister(name: String) {
            registryLock.withLock {
                registry.remove(name)
            }
        }
    }
}
