package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.component.media.VKBindGroup
import com.nexustools.genericui.component.media.VKBuffer
import com.nexustools.genericui.component.media.VKComputePipeline
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.component.media.VKShaderModule
import com.nexustools.genericui.component.media.VKTexture

/**
 * Server-side isolated GPU resource namespace owned by a single client (`clientId`).
 *
 * Ensures Tab A's buffers, textures, shaders, compute pipelines, and shared surface rings cannot
 * be accessed, mutated, or destroyed by Tab B.
 */
class GpuContextNamespace(
    val clientId: String,
    val contextId: Long
) {
    class SurfaceEntry(
        val surfaceId: Long,
        var descriptor: GpuSharedSurfaceDescriptor,
        var ring: GpuSharedSurfaceRing
    )

    val buffers: MutableMap<Long, VKBuffer> = LinkedHashMap()
    val bufferSizes: MutableMap<Long, Int> = LinkedHashMap()
    val textures: MutableMap<Long, VKTexture> = LinkedHashMap()
    val textureDimensions: MutableMap<Long, Pair<Int, Int>> = LinkedHashMap()
    val texturePlanes: MutableMap<Pair<Long, Int>, ByteArray> = LinkedHashMap()
    val shaders: MutableMap<Long, VKShaderModule> = LinkedHashMap()
    val pipelines: MutableMap<Long, VKComputePipeline> = LinkedHashMap()
    val pipelineBindings: MutableMap<Long, MutableMap<Int, Long>> = LinkedHashMap()
    val bindGroups: MutableMap<Long, VKBindGroup> = LinkedHashMap()
    val surfaces: MutableMap<Long, SurfaceEntry> = LinkedHashMap()

    var boundPipelineId: Long? = null
    val boundStorageBuffers: MutableMap<Int, Long> = LinkedHashMap()
    var pushConstants: ByteArray = ByteArray(0)

    fun requireBuffer(bufferId: Long): VKBuffer =
        buffers[bufferId]
            ?: throw IllegalArgumentException("Buffer $bufferId does not exist in client '$clientId' namespace")

    fun requireTexture(textureId: Long): VKTexture =
        textures[textureId]
            ?: throw IllegalArgumentException("Texture $textureId does not exist in client '$clientId' namespace")

    fun requireShader(shaderId: Long): VKShaderModule =
        shaders[shaderId]
            ?: throw IllegalArgumentException("Shader $shaderId does not exist in client '$clientId' namespace")

    fun requirePipeline(pipelineId: Long): VKComputePipeline =
        pipelines[pipelineId]
            ?: throw IllegalArgumentException("Pipeline $pipelineId does not exist in client '$clientId' namespace")

    fun requireSurface(surfaceId: Long): SurfaceEntry =
        surfaces[surfaceId]
            ?: throw IllegalArgumentException("Surface $surfaceId does not exist in client '$clientId' namespace")

    fun estimatedResourceBytes(): Long {
        var total = 0L
        for (sz in bufferSizes.values) {
            total += sz.toLong().coerceAtLeast(0L)
        }
        for ((w, h) in textureDimensions.values) {
            total += w.toLong().coerceAtLeast(1L) * h.toLong().coerceAtLeast(1L) * 4L
        }
        for (entry in surfaces.values) {
            total += entry.descriptor.totalRingBytes.toLong()
        }
        return total
    }

    fun destroyAll(vkContext: VKContext) {
        for (bg in bindGroups.values) {
            try {
                vkContext.destroyBindGroup(bg)
            } catch (_: Throwable) {
            }
        }
        bindGroups.clear()
        for (pipe in pipelines.values) {
            try {
                vkContext.destroyComputePipeline(pipe)
            } catch (_: Throwable) {
            }
        }
        pipelines.clear()
        pipelineBindings.clear()
        for (shader in shaders.values) {
            try {
                vkContext.destroyShaderModule(shader)
            } catch (_: Throwable) {
            }
        }
        shaders.clear()
        for (tex in textures.values) {
            try {
                vkContext.destroyTexture(tex)
            } catch (_: Throwable) {
            }
        }
        textures.clear()
        textureDimensions.clear()
        texturePlanes.clear()
        for (buf in buffers.values) {
            try {
                vkContext.destroyBuffer(buf)
            } catch (_: Throwable) {
            }
        }
        buffers.clear()
        bufferSizes.clear()
        for (entry in surfaces.values) {
            try {
                entry.ring.close()
            } catch (_: Throwable) {
            }
        }
        surfaces.clear()
        boundPipelineId = null
        boundStorageBuffers.clear()
        pushConstants = ByteArray(0)
    }
}
