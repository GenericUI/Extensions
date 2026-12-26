@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.gpu.GpuBuffer
import com.nexustools.genericui.ext.gpu.GpuBufferUsage
import com.nexustools.genericui.ext.gpu.GpuOffscreenContext
import com.nexustools.genericui.ext.gpu.GpuShaderProgram
import com.nexustools.genericui.ext.gpu.GpuTexture
import com.nexustools.genericui.ext.gpu.system.SystemGpuShaderCache
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.atomics.AtomicInt
import kotlin.random.Random

private class StubShaderCacheGpuContext(
    override val backendType: GpuBackendType,
    override val deviceName: String
) : GpuOffscreenContext {
    override val apiVersion: String = "1.0"
    override val vkContext: VKContext? = null
    override val glContext: GLContext? = null

    private var nextId = 1L
    val compileCount: Int
        get() = compiledIds.size
    val compiledIds = mutableListOf<Long>()
    val destroyedIds = mutableListOf<Long>()

    override fun uploadTexture(imageBuffer: ImageBuffer): GpuTexture =
        GpuTexture(1L, imageBuffer.width, imageBuffer.height, imageBuffer.pixelFormat, backendType)

    override fun updateTexture(texture: GpuTexture, imageBuffer: ImageBuffer) {}

    override fun createEmptyTexture(width: Int, height: Int, pixelFormat: PixelFormat): GpuTexture =
        GpuTexture(1L, width, height, pixelFormat, backendType)

    override fun downloadTexture(texture: GpuTexture): ImageBuffer = ImageBuffer(1, 1, PixelFormat.RGBA_8888)

    override fun destroyTexture(texture: GpuTexture) {}

    override fun createBuffer(sizeBytes: Long, usage: GpuBufferUsage): GpuBuffer =
        GpuBuffer(1L, sizeBytes, usage, backendType)

    override fun uploadBufferFloats(buffer: GpuBuffer, data: FloatArray) {}

    override fun destroyBuffer(buffer: GpuBuffer) {}

    override fun compileComputeOrFragmentKernel(
        vulkanGlsl450: String,
        gles300Shader: String
    ): GpuShaderProgram {
        val id = nextId++
        compiledIds.add(id)
        return GpuShaderProgram(
            id = id,
            vulkanGlsl450Source = vulkanGlsl450,
            gles300ShaderSource = gles300Shader,
            backendType = backendType
        )
    }

    override fun destroyShaderProgram(program: GpuShaderProgram) {
        destroyedIds.add(program.id)
    }

    override fun dispatchImageKernel(
        program: GpuShaderProgram,
        inputs: List<GpuTexture>,
        output: GpuTexture,
        uniforms: FloatArray
    ) {}
}

@JestSuite
val entryRefSnapshotRegressionSuite: JestSuiteNode = jestSuite("EntryRefSnapshotRegressionTest") {

    afterEach {
        SystemGpuShaderCache.clear(null)
    }

    it("SystemGpuShaderCache.clear removes matching context entries without ConcurrentModificationException") {
        val ctxA = StubShaderCacheGpuContext(GpuBackendType.VULKAN, "RegressionDeviceA-${Random.nextInt(100000)}")
        val ctxB = StubShaderCacheGpuContext(GpuBackendType.VULKAN, "RegressionDeviceB-${Random.nextInt(100000)}")

        val progA1 = SystemGpuShaderCache.getOrCompile(ctxA, "shader-1", "vk1", "gl1")
        val progA2 = SystemGpuShaderCache.getOrCompile(ctxA, "shader-2", "vk2", "gl2")
        val progB1 = SystemGpuShaderCache.getOrCompile(ctxB, "shader-1", "vk3", "gl3")

        expect(ctxA.compileCount).toEqual(2)
        expect(ctxB.compileCount).toEqual(1)

        // Clearing ctxA snapshots entries before destroying and removing; must not throw ConcurrentModificationException.
        SystemGpuShaderCache.clear(ctxA)

        expect(ctxA.destroyedIds).toEqual(listOf(progA1.id, progA2.id))
        expect(ctxB.destroyedIds.isEmpty()).toBe(true)

        // ctxB entry must still be cached, while ctxA must recompile.
        val cachedB1 = SystemGpuShaderCache.getOrCompile(ctxB, "shader-1", "vk3", "gl3")
        expect(cachedB1).toEqual(progB1)
        expect(ctxB.compileCount).toEqual(1)

        val recompiledA1 = SystemGpuShaderCache.getOrCompile(ctxA, "shader-1", "vk1", "gl1")
        expect(ctxA.compileCount).toEqual(3)
        expect(recompiledA1.id).toEqual(3L)
    }

    it("KNodeGpuProcessTransport fails all pending requests cleanly on close without ConcurrentModificationException", timeoutMs = 15_000L) {
        val transport = KNodeGpuProcessTransport()
        val endpoint = "entryref-reg-${Random.nextInt(100000, 999999)}"
        val gate = CompletableDeferred<Unit>()
        val receivedRequests = AtomicInt(0)

        try {
            val started = transport.startServer(endpoint, "") { req ->
                check(receivedRequests.fetchAndAdd(1) >= 0)
                gate.await()
                GpuProcessIpcMessage.ok(req.id, req.clientId)
            }
            expect(started).toBe(true)

            val resolved = transport.resolvedEndpoint ?: endpoint
            val channel = transport.openClientSession(resolved, "", "reg-client", timeoutMs = 5_000)
            expect(channel).toBeNotNull()
            val nonNullChannel = channel!!

            val results = coroutineScope {
                val pending = (1..3).map { idx ->
                    async {
                        nonNullChannel.sendRequest(
                            GpuProcessIpcMessage(
                                type = GpuProcessPacketTypes.PING,
                                clientId = "reg-client",
                                authToken = "tok-$idx"
                            ),
                            timeoutMs = 5_000L
                        )
                    }
                }
                withTimeout(5_000L) {
                    while (receivedRequests.load() < 3) {
                        delay(10L)
                    }
                }
                // Triggers failAllPending() while all 3 requests are in pendingReplies.
                nonNullChannel.close()
                gate.complete(Unit)
                withTimeout(5_000L) {
                    pending.awaitAll()
                }
            }

            expect(results.size).toEqual(3)
            for (res in results) {
                expect(res.type).toEqual(GpuProcessPacketTypes.RES_ERROR)
                expect(res.error).toBeNotNull()
            }
        } finally {
            gate.complete(Unit)
            transport.close()
        }
    }
}
