package com.nexustools.genericui.ext.gpu.system

import com.nexustools.genericui.ext.gpu.GpuOffscreenContext
import com.nexustools.genericui.ext.gpu.GpuShaderProgram
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CancellationException

/**
 * Shared system-target (`:extensions:graphics:gpu` `systemMain`) shader program cache for Vulkan (`#version 450`)
 * and OpenGL ES (`#version 300 es`) offscreen and surface GPU contexts across Desktop, Swing, and Mobile.
 *
 * Not included on `:web`, where WebGPU/WebGL2 shader pipelines are managed by the browser DOM context.
 */
object SystemGpuShaderCache {

    private val lock = KNodePlatformLock()
    private val cachedPrograms = LinkedHashMap<String, GpuShaderProgram>()

    /**
     * Retrieves a cached [GpuShaderProgram] for [shaderKey] on [gpuContext], or compiles and caches
     * [vulkanGlsl450] + [gles300Shader] on first use.
     */
    fun getOrCompile(
        gpuContext: GpuOffscreenContext,
        shaderKey: String,
        vulkanGlsl450: String,
        gles300Shader: String
    ): GpuShaderProgram {
        val compositeKey = "${gpuContext.backendType}:${gpuContext.deviceName}:$shaderKey"
        lock.withLock { cachedPrograms[compositeKey] }?.let { return it }
        val compiled = gpuContext.compileComputeOrFragmentKernel(
            vulkanGlsl450 = vulkanGlsl450,
            gles300Shader = gles300Shader
        )
        lock.withLock {
            cachedPrograms[compositeKey] = compiled
        }
        return compiled
    }

    /**
     * Clears the compiled shader cache on [gpuContext].
     */
    fun clear(gpuContext: GpuOffscreenContext? = null) {
        if (gpuContext != null) {
            val prefix = "${gpuContext.backendType}:${gpuContext.deviceName}:"
            val toRemove = lock.withLock {
                cachedPrograms.entries
                    .filter { it.key.startsWith(prefix) }
                    .map { it.key to it.value }
                    .also { matches ->
                        for ((k, _) in matches) {
                            cachedPrograms.remove(k)
                        }
                    }
            }
            for ((_, prog) in toRemove) {
                try {
                    gpuContext.destroyShaderProgram(prog)
                } catch (e: CancellationException) {
                    throw e
                } catch (err: Error) {
                    throw err
                } catch (_: Exception) {
                    // Best-effort cleanup of stale shader handles on context teardown.
                }
            }
        } else {
            lock.withLock { cachedPrograms.clear() }
        }
    }
}
