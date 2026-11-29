@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.concurrent.atomics.ExperimentalAtomicApi::class
)

package com.nexustools.genericui.ext.gpuprocess

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.MAP_FAILED
import platform.posix.MAP_SHARED
import platform.posix.O_CREAT
import platform.posix.O_RDWR
import platform.posix.PROT_READ
import platform.posix.PROT_WRITE
import platform.posix.close
import platform.posix.errno
import platform.posix.ftruncate
import platform.posix.memcpy
import platform.posix.mmap
import platform.posix.munmap
import platform.posix.open
import platform.posix.shm_open
import platform.posix.shm_unlink
import platform.posix.unlink
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong

/**
 * macOS (`macosArm64`) [GpuPlatformSurfaceBridge] using POSIX `shm_open` + `mmap` with
 * `IOSURFACE` descriptor metadata.
 */
actual object GpuPlatformSurfaceBridge {

    actual fun preferredSharedHandleMode(): GpuSharedHandleMode = GpuSharedHandleMode.IOSURFACE

    actual fun createSharedMemoryBacking(name: String, totalBytes: Int): GpuSharedMemoryBacking {
        val safeBytes = totalBytes.coerceAtLeast(64)
        val shmName = "/gush_${fnv1a64Hex(name)}"
        var isNamedShm = true
        var backingPath = shmName
        var fd = shm_open(shmName, O_CREAT or O_RDWR, 0x180.convert())
        if (fd < 0) {
            isNamedShm = false
            backingPath = "/tmp/gush_${fnv1a64Hex(name)}.shm"
            fd = open(backingPath, O_CREAT or O_RDWR, 0x180)
        }
        if (fd < 0) {
            throw IllegalStateException("Failed to create macOS shared surface '$name' (errno=$errno)")
        }
        if (ftruncate(fd, safeBytes.convert()) != 0) {
            val err = errno
            close(fd)
            throw IllegalStateException("ftruncate failed for '$backingPath' (errno=$err)")
        }
        val ptr = mmap(null, safeBytes.convert(), PROT_READ or PROT_WRITE, MAP_SHARED, fd, 0)
        if (ptr == null || ptr == MAP_FAILED) {
            val err = errno
            close(fd)
            throw IllegalStateException("mmap failed for '$backingPath' (errno=$err)")
        }
        return MacosSurfaceBacking(name, backingPath, safeBytes, fd, ptr, isNamedShm)
    }

    actual fun openSharedMemoryBacking(name: String, totalBytes: Int): GpuSharedMemoryBacking? {
        val safeBytes = totalBytes.coerceAtLeast(64)
        val shmName = "/gush_${fnv1a64Hex(name)}"
        var isNamedShm = true
        var backingPath = shmName
        var fd = shm_open(shmName, O_RDWR, 0.convert())
        if (fd < 0) {
            isNamedShm = false
            backingPath = "/tmp/gush_${fnv1a64Hex(name)}.shm"
            fd = open(backingPath, O_RDWR, 0)
        }
        if (fd < 0) return null
        val ptr = mmap(null, safeBytes.convert(), PROT_READ or PROT_WRITE, MAP_SHARED, fd, 0)
        if (ptr == null || ptr == MAP_FAILED) {
            close(fd)
            return null
        }
        return MacosSurfaceBacking(name, backingPath, safeBytes, fd, ptr, isNamedShm)
    }

    private fun fnv1a64Hex(text: String): String {
        var h = -3750763034362895579L
        val prime = 1099511628211L
        for (b in text.encodeToByteArray()) {
            h = h xor (b.toLong() and 0xFFL)
            h *= prime
        }
        val hex = "0123456789abcdef"
        val chars = CharArray(16)
        for (i in 15 downTo 0) {
            chars[i] = hex[(h and 0xFL).toInt()]
            h = h ushr 4
        }
        return chars.concatToString()
    }

    private class MacosSurfaceBacking(
        override val name: String,
        private val backingPath: String,
        override val totalBytes: Int,
        private val fd: Int,
        private val mapPtr: COpaquePointer,
        private val isNamedShm: Boolean
    ) : GpuSharedMemoryBacking {
        private val closedFlag = AtomicBoolean(false)
        private val fence = AtomicLong(0L)
        private val byteBase: CPointer<ByteVar> = mapPtr.reinterpret()

        override val sharedHandleMode: GpuSharedHandleMode = GpuSharedHandleMode.IOSURFACE
        override val osHandleToken: String = "macos-iosurface-shm:$backingPath:fd=$fd"
        override val isClosed: Boolean
            get() = closedFlag.load()

        override fun readInt32Volatile(byteOffset: Int): Int {
            check(!isClosed) { "Shared memory '$name' is closed." }
            return (byteBase + byteOffset)!!.reinterpret<IntVar>().pointed.value
        }

        override fun writeInt32Volatile(byteOffset: Int, value: Int) {
            check(!isClosed) { "Shared memory '$name' is closed." }
            (byteBase + byteOffset)!!.reinterpret<IntVar>().pointed.value = value
        }

        override fun readInt64Volatile(byteOffset: Int): Long {
            check(!isClosed) { "Shared memory '$name' is closed." }
            return (byteBase + byteOffset)!!.reinterpret<LongVar>().pointed.value
        }

        override fun writeInt64Volatile(byteOffset: Int, value: Long) {
            check(!isClosed) { "Shared memory '$name' is closed." }
            (byteBase + byteOffset)!!.reinterpret<LongVar>().pointed.value = value
        }

        override fun memoryBarrier() {
            fence.fetchAndAdd(1L)
        }

        override fun readBytes(offset: Int, dst: ByteArray, dstOffset: Int, length: Int) {
            if (length <= 0) return
            check(!isClosed) { "Shared memory '$name' is closed." }
            dst.usePinned { pinned ->
                memcpy(pinned.addressOf(dstOffset), byteBase + offset, length.convert())
            }
        }

        override fun writeBytes(offset: Int, src: ByteArray, srcOffset: Int, length: Int) {
            if (length <= 0) return
            check(!isClosed) { "Shared memory '$name' is closed." }
            src.usePinned { pinned ->
                memcpy(byteBase + offset, pinned.addressOf(srcOffset), length.convert())
            }
        }

        override fun close(unlinkOnClose: Boolean) {
            if (!closedFlag.compareAndSet(false, true)) return
            munmap(mapPtr, totalBytes.convert())
            if (fd >= 0) close(fd)
            if (unlinkOnClose) {
                if (isNamedShm) {
                    shm_unlink(backingPath)
                } else {
                    unlink(backingPath)
                }
            }
        }
    }
}
