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
class InMemoryGpuSharedMemoryBacking private constructor(
    override val name: String,
    override val totalBytes: Int,
    override val sharedHandleMode: GpuSharedHandleMode,
    override val osHandleToken: String,
    private val state: SharedBufferState
) : GpuSharedMemoryBacking {

    constructor(
        name: String,
        totalBytes: Int,
        sharedHandleMode: GpuSharedHandleMode = GpuSharedHandleMode.IN_MEMORY,
        osHandleToken: String = "in-memory:$name"
    ) : this(
        name = name,
        totalBytes = totalBytes,
        sharedHandleMode = sharedHandleMode,
        osHandleToken = osHandleToken,
        state = SharedBufferState(ByteArray(totalBytes.coerceAtLeast(64)))
    )

    private class SharedBufferState(
        val data: ByteArray
    ) {
        val lock = KNodePlatformLock()
        val fence = AtomicLong(0L)
        val unlinked = AtomicBoolean(false)
    }

    private val closedFlag = AtomicBoolean(false)

    override val isClosed: Boolean
        get() = closedFlag.load()

    override fun readInt32Volatile(byteOffset: Int): Int = state.lock.withLock {
        check(!isClosed) { "Shared memory '$name' is closed." }
        GpuCommandEncoder.readIntLE(state.data, byteOffset)
    }

    override fun writeInt32Volatile(byteOffset: Int, value: Int) {
        state.lock.withLock {
            check(!isClosed) { "Shared memory '$name' is closed." }
            GpuCommandEncoder.writeIntLE(state.data, byteOffset, value)
        }
    }

    override fun readInt64Volatile(byteOffset: Int): Long = state.lock.withLock {
        check(!isClosed) { "Shared memory '$name' is closed." }
        GpuCommandEncoder.readLongLE(state.data, byteOffset)
    }

    override fun writeInt64Volatile(byteOffset: Int, value: Long) {
        state.lock.withLock {
            check(!isClosed) { "Shared memory '$name' is closed." }
            GpuCommandEncoder.writeLongLE(state.data, byteOffset, value)
        }
    }

    override fun memoryBarrier() {
        state.fence.fetchAndAdd(1L)
    }

    override fun readBytes(offset: Int, dst: ByteArray, dstOffset: Int, length: Int) {
        if (length <= 0) return
        state.lock.withLock {
            check(!isClosed) { "Shared memory '$name' is closed." }
            state.data.copyInto(dst, dstOffset, offset, offset + length)
        }
    }

    override fun writeBytes(offset: Int, src: ByteArray, srcOffset: Int, length: Int) {
        if (length <= 0) return
        state.lock.withLock {
            check(!isClosed) { "Shared memory '$name' is closed." }
            src.copyInto(state.data, offset, srcOffset, srcOffset + length)
        }
    }

    override fun close(unlinkOnClose: Boolean) {
        if (closedFlag.compareAndSet(false, true) && unlinkOnClose) {
            state.unlinked.store(true)
            unregister(name)
        }
    }

    private fun openView(): InMemoryGpuSharedMemoryBacking =
        InMemoryGpuSharedMemoryBacking(
            name = name,
            totalBytes = totalBytes,
            sharedHandleMode = sharedHandleMode,
            osHandleToken = osHandleToken,
            state = state
        )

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
            val primary = registry[name] ?: return@withLock null
            if (primary.isClosed || primary.state.unlinked.load()) return@withLock null
            primary.openView()
        }

        fun unregister(name: String) {
            registryLock.withLock {
                registry.remove(name)
            }
        }
    }
}
