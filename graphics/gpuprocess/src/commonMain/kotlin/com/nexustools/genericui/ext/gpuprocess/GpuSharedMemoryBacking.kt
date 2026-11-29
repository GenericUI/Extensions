package com.nexustools.genericui.ext.gpuprocess

/**
 * Byte-addressable shared memory backing supporting volatile 32/64-bit header access and pixel
 * slot transfers across host and GPU processes.
 */
interface GpuSharedMemoryBacking {
    val name: String
    val totalBytes: Int
    val sharedHandleMode: GpuSharedHandleMode
    val osHandleToken: String
    val isClosed: Boolean

    fun readInt32Volatile(byteOffset: Int): Int
    fun writeInt32Volatile(byteOffset: Int, value: Int)
    fun readInt64Volatile(byteOffset: Int): Long
    fun writeInt64Volatile(byteOffset: Int, value: Long)
    fun memoryBarrier()
    fun readBytes(offset: Int, dst: ByteArray, dstOffset: Int, length: Int)
    fun writeBytes(offset: Int, src: ByteArray, srcOffset: Int, length: Int)
    fun close(unlinkOnClose: Boolean = false)
}
