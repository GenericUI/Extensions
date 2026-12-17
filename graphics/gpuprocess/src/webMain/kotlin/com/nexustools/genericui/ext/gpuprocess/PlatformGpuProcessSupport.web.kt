package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.component.media.VKContext
import com.nexustools.knode.modules.crypto.KNodeCrypto
import com.nexustools.knode.runtime.KNodeModuleId
import com.nexustools.knode.runtime.KNodeModuleRegistry
import com.nexustools.knode.web.KNodeWebRuntime

/**
 * Web (`jsMain` / `wasmJsMain`) implementation of [PlatformGpuProcessSupport].
 */
actual object PlatformGpuProcessSupport {
    actual fun currentProcessId(): Long? = null

    actual fun closeComputeContext(context: VKContext) {
        // WebGPU/Software compute contexts require no native handle disposal.
    }

    actual fun secureRandomBytes(size: Int): ByteArray {
        if (KNodeModuleRegistry.getOrNull(KNodeModuleId.CRYPTO) == null) {
            KNodeWebRuntime.install()
        }
        return KNodeCrypto.randomBytes(size).toByteArray()
    }
}
