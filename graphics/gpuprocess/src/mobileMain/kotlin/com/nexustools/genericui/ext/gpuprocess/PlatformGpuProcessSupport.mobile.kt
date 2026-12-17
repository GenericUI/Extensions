package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.component.media.VKContext
import com.nexustools.knode.modules.crypto.KNodeCrypto
import com.nexustools.knode.runtime.KNodeProcess
import kotlinx.coroutines.CancellationException

/**
 * Mobile (`androidMain` / `iosMain`) implementation of [PlatformGpuProcessSupport].
 */
actual object PlatformGpuProcessSupport {
    actual fun currentProcessId(): Long? = try {
        KNodeProcess.pid.toLong()
    } catch (_: UnsupportedOperationException) {
        null
    }

    actual fun closeComputeContext(context: VKContext) {
        try {
            (context as? AutoCloseable)?.close()
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (_: Exception) {
        }
    }

    actual fun secureRandomBytes(size: Int): ByteArray =
        KNodeCrypto.randomBytes(size).toByteArray()
}
