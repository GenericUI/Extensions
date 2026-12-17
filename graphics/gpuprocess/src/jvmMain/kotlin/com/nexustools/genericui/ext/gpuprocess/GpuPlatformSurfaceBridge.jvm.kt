package com.nexustools.genericui.ext.gpuprocess

import java.io.IOException
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * JVM [GpuPlatformSurfaceBridge] using memory-mapped `FileChannel` (`MappedByteBuffer`) rings for
 * Swing host <-> GPU subprocess surface transport.
 */
actual object GpuPlatformSurfaceBridge {

    actual fun preferredSharedHandleMode(): GpuSharedHandleMode = GpuSharedHandleMode.SHM_RING

    actual fun createSharedMemoryBacking(name: String, totalBytes: Int): GpuSharedMemoryBacking {
        val safeBytes = totalBytes.coerceAtLeast(64)
        val path = resolveBackingPath(name)
        val parent = path.parent
        if (parent != null) {
            Files.createDirectories(parent)
        }
        val channel = FileChannel.open(
            path,
            StandardOpenOption.CREATE,
            StandardOpenOption.READ,
            StandardOpenOption.WRITE
        )
        return try {
            channel.truncate(safeBytes.toLong())
            val mapped = channel.map(FileChannel.MapMode.READ_WRITE, 0L, safeBytes.toLong())
            mapped.order(ByteOrder.LITTLE_ENDIAN)
            JvmMappedSurfaceBacking(name, safeBytes, path, channel, mapped)
        } catch (e: CancellationException) {
            closeQuietly(channel)
            throw e
        } catch (err: Error) {
            closeQuietly(channel)
            throw err
        } catch (t: Exception) {
            closeQuietly(channel)
            throw t
        }
    }

    actual fun openSharedMemoryBacking(name: String, totalBytes: Int): GpuSharedMemoryBacking? {
        val safeBytes = totalBytes.coerceAtLeast(64)
        val path = resolveBackingPath(name)
        if (!Files.isRegularFile(path)) return null
        val channel = FileChannel.open(
            path,
            StandardOpenOption.READ,
            StandardOpenOption.WRITE
        )
        return try {
            val mapped = channel.map(FileChannel.MapMode.READ_WRITE, 0L, safeBytes.toLong())
            mapped.order(ByteOrder.LITTLE_ENDIAN)
            JvmMappedSurfaceBacking(name, safeBytes, path, channel, mapped)
        } catch (e: CancellationException) {
            closeQuietly(channel)
            throw e
        } catch (err: Error) {
            closeQuietly(channel)
            throw err
        } catch (_: IOException) {
            closeQuietly(channel)
            null
        } catch (_: RuntimeException) {
            closeQuietly(channel)
            null
        }
    }

    private fun closeQuietly(channel: FileChannel) {
        try {
            channel.close()
        } catch (_: IOException) {
        }
    }

    private fun resolveBackingPath(rawName: String): Path {
        val clean = rawName.trim().replace(Regex("[^A-Za-z0-9_.-]"), "_").ifEmpty { "surface" }
        val hash = fnv1a64Hex(rawName)
        val fileName = "gush_${hash}_${clean.take(32)}.shm"
        val devShm = Paths.get("/dev/shm")
        if (Files.isDirectory(devShm) && Files.isWritable(devShm)) {
            return devShm.resolve(fileName)
        }
        val tmpRoot = System.getProperty("java.io.tmpdir").orEmpty().ifBlank { "/tmp" }
        return Paths.get(tmpRoot, "genericui-gpu-shm", fileName)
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

    private class JvmMappedSurfaceBacking(
        override val name: String,
        override val totalBytes: Int,
        private val path: Path,
        private val channel: FileChannel,
        private val mapped: MappedByteBuffer
    ) : GpuSharedMemoryBacking {
        private val closedFlag = AtomicBoolean(false)
        private val fence = AtomicLong(0L)

        override val sharedHandleMode: GpuSharedHandleMode = GpuSharedHandleMode.SHM_RING
        override val osHandleToken: String = "jvm-mmap:${path.toAbsolutePath()}"
        override val isClosed: Boolean
            get() = closedFlag.get()

        override fun readInt32Volatile(byteOffset: Int): Int {
            check(!isClosed) { "Shared memory '$name' is closed." }
            return synchronized(mapped) { mapped.getInt(byteOffset) }
        }

        override fun writeInt32Volatile(byteOffset: Int, value: Int) {
            check(!isClosed) { "Shared memory '$name' is closed." }
            synchronized(mapped) { mapped.putInt(byteOffset, value) }
        }

        override fun readInt64Volatile(byteOffset: Int): Long {
            check(!isClosed) { "Shared memory '$name' is closed." }
            return synchronized(mapped) { mapped.getLong(byteOffset) }
        }

        override fun writeInt64Volatile(byteOffset: Int, value: Long) {
            check(!isClosed) { "Shared memory '$name' is closed." }
            synchronized(mapped) { mapped.putLong(byteOffset, value) }
        }

        override fun memoryBarrier() {
            fence.incrementAndGet()
        }

        override fun readBytes(offset: Int, dst: ByteArray, dstOffset: Int, length: Int) {
            if (length <= 0) return
            check(!isClosed) { "Shared memory '$name' is closed." }
            synchronized(mapped) {
                val dup = mapped.duplicate()
                dup.position(offset)
                dup.get(dst, dstOffset, length)
            }
        }

        override fun writeBytes(offset: Int, src: ByteArray, srcOffset: Int, length: Int) {
            if (length <= 0) return
            check(!isClosed) { "Shared memory '$name' is closed." }
            synchronized(mapped) {
                val dup = mapped.duplicate()
                dup.position(offset)
                dup.put(src, srcOffset, length)
            }
        }

        override fun close(unlinkOnClose: Boolean) {
            if (!closedFlag.compareAndSet(false, true)) return
            try {
                channel.close()
            } catch (_: IOException) {
            }
            if (unlinkOnClose) {
                try {
                    Files.deleteIfExists(path)
                } catch (_: IOException) {
                } catch (_: SecurityException) {
                }
            }
        }
    }
}
