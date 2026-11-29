@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.concurrent.atomics.ExperimentalAtomicApi::class
)

package com.nexustools.genericui.ext.gpuprocess

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointed
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.memcpy
import platform.windows.CloseHandle
import platform.windows.CreateFileMappingW
import platform.windows.FILE_MAP_ALL_ACCESS
import platform.windows.GetLastError
import platform.windows.HANDLE
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.MapViewOfFile
import platform.windows.OpenFileMappingW
import platform.windows.PAGE_READWRITE
import platform.windows.UnmapViewOfFile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong

/**
 * Windows (`mingwX64`) [GpuPlatformSurfaceBridge] backed by Win32 `CreateFileMappingW` /
 * `MapViewOfFile` shared memory + `DXGI_NT_HANDLE` descriptor capability metadata.
 */
actual object GpuPlatformSurfaceBridge {

    actual fun preferredSharedHandleMode(): GpuSharedHandleMode = GpuSharedHandleMode.DXGI_NT_HANDLE

    actual fun createSharedMemoryBacking(name: String, totalBytes: Int): GpuSharedMemoryBacking {
        val safeBytes = totalBytes.coerceAtLeast(64)
        val winName = toWin32MappingName(name)
        val handle = CreateFileMappingW(
            hFile = INVALID_HANDLE_VALUE,
            lpFileMappingAttributes = null,
            flProtect = PAGE_READWRITE.toUInt(),
            dwMaximumSizeHigh = 0u,
            dwMaximumSizeLow = safeBytes.toUInt(),
            lpName = winName
        ) ?: throw IllegalStateException("CreateFileMappingW failed for '$winName' (err=${GetLastError()})")

        val viewPtr = MapViewOfFile(
            hFileMappingObject = handle,
            dwDesiredAccess = FILE_MAP_ALL_ACCESS.toUInt(),
            dwFileOffsetHigh = 0u,
            dwFileOffsetLow = 0u,
            dwNumberOfBytesToMap = safeBytes.convert()
        ) ?: run {
            val err = GetLastError()
            CloseHandle(handle)
            throw IllegalStateException("MapViewOfFile failed for '$winName' (err=$err)")
        }
        return WindowsSurfaceBacking(name, winName, safeBytes, handle, viewPtr)
    }

    actual fun openSharedMemoryBacking(name: String, totalBytes: Int): GpuSharedMemoryBacking? {
        val safeBytes = totalBytes.coerceAtLeast(64)
        val winName = toWin32MappingName(name)
        val handle = OpenFileMappingW(
            dwDesiredAccess = FILE_MAP_ALL_ACCESS.toUInt(),
            bInheritHandle = 0,
            lpName = winName
        ) ?: return null
        val viewPtr = MapViewOfFile(
            hFileMappingObject = handle,
            dwDesiredAccess = FILE_MAP_ALL_ACCESS.toUInt(),
            dwFileOffsetHigh = 0u,
            dwFileOffsetLow = 0u,
            dwNumberOfBytesToMap = safeBytes.convert()
        ) ?: run {
            CloseHandle(handle)
            return null
        }
        return WindowsSurfaceBacking(name, winName, safeBytes, handle, viewPtr)
    }

    private fun toWin32MappingName(rawName: String): String {
        val hash = fnv1a64Hex(rawName)
        return "Local\\GenericUI_GUSH_$hash"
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

    private class WindowsSurfaceBacking(
        override val name: String,
        winName: String,
        override val totalBytes: Int,
        private val mappingHandle: HANDLE,
        private val viewPtr: CPointer<out CPointed>
    ) : GpuSharedMemoryBacking {
        private val closedFlag = AtomicBoolean(false)
        private val fence = AtomicLong(0L)
        private val byteBase: CPointer<ByteVar> = viewPtr.reinterpret()

        override val sharedHandleMode: GpuSharedHandleMode = GpuSharedHandleMode.DXGI_NT_HANDLE
        override val osHandleToken: String = "win32-dxgi-shm:$winName:${mappingHandle.toLong()}"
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
                memcpy(pinned.addressOf(dstOffset), byteBase + offset, length.toULong())
            }
        }

        override fun writeBytes(offset: Int, src: ByteArray, srcOffset: Int, length: Int) {
            if (length <= 0) return
            check(!isClosed) { "Shared memory '$name' is closed." }
            src.usePinned { pinned ->
                memcpy(byteBase + offset, pinned.addressOf(srcOffset), length.toULong())
            }
        }

        override fun close(unlinkOnClose: Boolean) {
            if (!closedFlag.compareAndSet(false, true)) return
            UnmapViewOfFile(viewPtr)
            if (mappingHandle != INVALID_HANDLE_VALUE) {
                CloseHandle(mappingHandle)
            }
        }
    }
}
