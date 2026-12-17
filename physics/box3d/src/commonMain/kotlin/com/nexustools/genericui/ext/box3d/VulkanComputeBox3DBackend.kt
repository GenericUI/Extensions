package com.nexustools.genericui.ext.box3d

import com.nexustools.genericui.component.media.GpuShaderStageSource
import com.nexustools.genericui.component.media.VKBindGroup
import com.nexustools.genericui.component.media.VKBindGroupDescriptor
import com.nexustools.genericui.component.media.VKBindGroupEntry
import com.nexustools.genericui.component.media.VKBindingLayout
import com.nexustools.genericui.component.media.VKBindingType
import com.nexustools.genericui.component.media.VKBuffer
import com.nexustools.genericui.component.media.VKBufferDescriptor
import com.nexustools.genericui.component.media.VKBufferUsage
import com.nexustools.genericui.component.media.VKComputePipeline
import com.nexustools.genericui.component.media.VKComputePipelineDescriptor
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.component.media.VKMemoryBarrierScope
import com.nexustools.genericui.component.media.VKShaderModule
import com.nexustools.genericui.enums.media.ShaderType
import com.nexustools.genericui.ext.gpu.GpuComputeFactory
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.ext.gpu.SoftwareVulkanComputeContext
import kotlinx.coroutines.CancellationException
import kotlin.math.min

/**
 * Hardware-accelerated Vulkan Compute [Physics3DSolverBackend] executing the 6-pass GLSL 450
 * 3D rigid-body solver pipeline (`integrate_forces_aabb`, `broadphase`, `narrowphase`,
 * `solve_velocity`, `integrate_positions`, `solve_position_and_export`) over aligned `std430` SSBOs.
 *
 * Automatically falls back to [SoftwareVulkanComputeContext] / [CpuBox3DBackend] when hardware
 * Vulkan or runtime SPIR-V compilation is unavailable or when [World3DConfig.forceSoftware] is set.
 */
class VulkanComputeBox3DBackend(
    private val config: World3DConfig
) : Physics3DSolverBackend {

    private val cpuFallback = CpuBox3DBackend()
    private val vkContext: VKContext?
    private val useGpuPipeline: Boolean

    override val executionMode: GpuExecutionMode

    private val shaderModules = mutableListOf<VKShaderModule>()
    private var pIntegrateForces: VKComputePipeline? = null
    private var pBroadphase: VKComputePipeline? = null
    private var pNarrowphase: VKComputePipeline? = null
    private var pSolveVelocity: VKComputePipeline? = null
    private var pIntegratePositions: VKComputePipeline? = null
    private var pSolvePositionExport: VKComputePipeline? = null

    private var bodyCap = 0
    private var colliderCap = 0
    private var pairCap = 0
    private var manifoldCap = 0

    private var bufBodies: VKBuffer? = null
    private var bufFlags: VKBuffer? = null
    private var bufColliders: VKBuffer? = null
    private var bufPairs: VKBuffer? = null
    private var bufManifolds: VKBuffer? = null
    private var bufScratch: VKBuffer? = null
    private var bufExport: VKBuffer? = null
    private var sharedBindGroup: VKBindGroup? = null

    private val pushBytes = ByteArray(32)
    private var disposed = false

    init {
        if (!config.enableVulkan) {
            vkContext = null
            useGpuPipeline = false
            executionMode = GpuExecutionMode.SOFTWARE
        } else {
            val ctx = GpuComputeFactory.createComputeContext(forceSoftware = config.forceSoftware)
            if (ctx.contextInfo.isHardwareCompute && !config.forceSoftware) {
                val compiled = compileAllPipelines(ctx)
                if (compiled) {
                    vkContext = ctx
                    useGpuPipeline = true
                    executionMode = GpuExecutionMode.HARDWARE
                } else {
                    closeContext(ctx)
                    vkContext = SoftwareVulkanComputeContext()
                    useGpuPipeline = false
                    executionMode = GpuExecutionMode.SOFTWARE
                }
            } else {
                vkContext = ctx
                useGpuPipeline = false
                executionMode = GpuExecutionMode.SOFTWARE
            }
        }
    }

    private fun compileAllPipelines(ctx: VKContext): Boolean {
        val sources = listOf(
            "box3d_integrate_forces_aabb" to Box3DComputeShaders.INTEGRATE_FORCES_AABB_GLSL,
            "box3d_broadphase" to Box3DComputeShaders.BROADPHASE_GLSL,
            "box3d_narrowphase" to Box3DComputeShaders.NARROWPHASE_GLSL,
            "box3d_solve_velocity" to Box3DComputeShaders.SOLVE_VELOCITY_GLSL,
            "box3d_integrate_positions" to Box3DComputeShaders.INTEGRATE_POSITIONS_GLSL,
            "box3d_solve_position_export" to Box3DComputeShaders.SOLVE_POSITION_EXPORT_GLSL
        )
        val allBindings = (0..6).map { VKBindingLayout(it, VKBindingType.STORAGE_BUFFER) }
        val built = mutableListOf<VKComputePipeline>()
        return try {
            for ((label, glsl) in sources) {
                val spirv = GpuComputeFactory.compileGlslComputeToSpirv(glsl, "main")
                if (spirv == null) {
                    cleanupPartialPipelines(ctx, built)
                    return false
                }
                val mod = ctx.createShaderModule(GpuShaderStageSource(stage = ShaderType.COMPUTE, spirvBytes = spirv))
                shaderModules.add(mod)
                val pipe = ctx.createComputePipeline(
                    VKComputePipelineDescriptor(
                        computeShader = mod,
                        entryPoint = "main",
                        bindings = allBindings,
                        pushConstantSizeBytes = 32,
                        label = label
                    )
                )
                built.add(pipe)
            }
            pIntegrateForces = built[0]
            pBroadphase = built[1]
            pNarrowphase = built[2]
            pSolveVelocity = built[3]
            pIntegratePositions = built[4]
            pSolvePositionExport = built[5]
            true
        } catch (e: CancellationException) {
            cleanupPartialPipelines(ctx, built)
            throw e
        } catch (err: Error) {
            cleanupPartialPipelines(ctx, built)
            throw err
        } catch (_: Exception) {
            cleanupPartialPipelines(ctx, built)
            false
        }
    }

    private fun cleanupPartialPipelines(ctx: VKContext, built: List<VKComputePipeline>) {
        for (pipe in built) {
            try {
                ctx.destroyComputePipeline(pipe)
            } catch (e: CancellationException) {
                throw e
            } catch (err: Error) {
                throw err
            } catch (_: Exception) {
            }
        }
        for (mod in shaderModules) {
            try {
                ctx.destroyShaderModule(mod)
            } catch (e: CancellationException) {
                throw e
            } catch (err: Error) {
                throw err
            } catch (_: Exception) {
            }
        }
        shaderModules.clear()
    }

    override fun step(world: World3D, dtSeconds: Float) {
        if (dtSeconds <= 0f) return
        val bodies = world.bodies
        if (bodies.isEmpty()) return

        if (!useGpuPipeline || vkContext == null || bodies.size < config.gpuBodyThreshold) {
            cpuFallback.step(world, dtSeconds)
            return
        }

        val colliders = ArrayList<Pair<Int, Collider3D>>(bodies.size * 2)
        var hasCpuOnlyFeatures = world.collisionListener != null
        for (bodyIdx in bodies.indices) {
            for (col in bodies[bodyIdx].colliders) {
                val st = col.shape.type
                if (st == ShapeType3D.CONVEX_HULL || st == ShapeType3D.TRI_MESH || st == ShapeType3D.HEIGHTFIELD || col.isSensor) {
                    hasCpuOnlyFeatures = true
                }
                colliders.add(bodyIdx to col)
            }
        }
        if (colliders.isEmpty() || hasCpuOnlyFeatures) {
            cpuFallback.step(world, dtSeconds)
            return
        }

        val ctx = vkContext
        val bodyCount = bodies.size
        val colliderCount = colliders.size
        ensureCapacity(ctx, bodyCount, colliderCount)
        uploadSceneBuffers(ctx, bodies, colliders)

        val velIters = world.velocityIterations.coerceAtLeast(1)
        val posIters = world.positionIterations.coerceAtLeast(1)
        val bg = sharedBindGroup!!
        val bodyGroups = (bodyCount + 63) / 64
        val colGroups = (colliderCount + 63) / 64
        val pass1Groups = (maxOf(bodyCount, colliderCount) + 63) / 64
        val pairGroups = (pairCap + 63) / 64
        val manifoldGroups = (manifoldCap + 63) / 64
        val hasJoints = world.joints.isNotEmpty()

        if (!hasJoints) {
            ctx.beginComputePass("box3d-6pass-step")
            ctx.fillBuffer(bufScratch!!, 0L, bodyCap.toLong() * 32L, 0)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.TRANSFER_WRITE_TO_SHADER_READ)

            // Pass 1: integrate_forces_aabb
            ctx.bindComputePipeline(pIntegrateForces!!)
            ctx.bindComputeGroup(0, bg)
            writePush4f(dtSeconds, world.gravity.x, world.gravity.y, world.gravity.z, bodyCount, colliderCount, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(pass1Groups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            // Pass 2: broadphase
            ctx.bindComputePipeline(pBroadphase!!)
            ctx.bindComputeGroup(0, bg)
            writePush4f(dtSeconds, world.gravity.x, world.gravity.y, world.gravity.z, bodyCount, colliderCount, pairCap, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(colGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            // Pass 3: narrowphase
            ctx.bindComputePipeline(pNarrowphase!!)
            ctx.bindComputeGroup(0, bg)
            writePush4f(dtSeconds, world.gravity.x, world.gravity.y, world.gravity.z, bodyCount, colliderCount, pairCap, manifoldCap)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(pairGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            // Pass 4: solve_velocity (graph coloring + Gauss-Seidel/Jacobi)
            recordGraphColoring(ctx, bg, dtSeconds, bodyCount, manifoldGroups)
            ctx.bindComputePipeline(pSolveVelocity!!)
            ctx.bindComputeGroup(0, bg)
            for (iter in 0 until velIters) {
                for (c in 0 until COLOR_ROUNDS) {
                    writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 2, c, 0, 0)
                    ctx.pushComputeConstants(0, pushBytes)
                    ctx.dispatchCompute(manifoldGroups, 1, 1)
                    ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                }
                writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 3, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(manifoldGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

                writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 4, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(bodyGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
            }

            // Pass 5: integrate_positions
            ctx.bindComputePipeline(pIntegratePositions!!)
            ctx.bindComputeGroup(0, bg)
            writePush4f(dtSeconds, world.gravity.x, world.gravity.y, world.gravity.z, bodyCount, colliderCount, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(bodyGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            // Pass 6: solve_position_and_export
            ctx.bindComputePipeline(pSolvePositionExport!!)
            ctx.bindComputeGroup(0, bg)
            for (iter in 0 until posIters) {
                for (c in 0 until COLOR_ROUNDS) {
                    writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 0, c, 0, 0)
                    ctx.pushComputeConstants(0, pushBytes)
                    ctx.dispatchCompute(manifoldGroups, 1, 1)
                    ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                }
                writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 1, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(manifoldGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

                writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 2, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(bodyGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
            }

            writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 3, 0, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(bodyGroups, 1, 1)
            ctx.endComputePass()
            ctx.flushAndWaitCompute()

            readbackAndFinish(ctx, world, bodies, colliders)
        } else {
            // Hybrid joint-aware step
            ctx.beginComputePass("box3d-pass1-3")
            ctx.fillBuffer(bufScratch!!, 0L, bodyCap.toLong() * 32L, 0)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.TRANSFER_WRITE_TO_SHADER_READ)
            ctx.bindComputePipeline(pIntegrateForces!!)
            ctx.bindComputeGroup(0, bg)
            writePush4f(dtSeconds, world.gravity.x, world.gravity.y, world.gravity.z, bodyCount, colliderCount, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(pass1Groups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            ctx.bindComputePipeline(pBroadphase!!)
            ctx.bindComputeGroup(0, bg)
            writePush4f(dtSeconds, world.gravity.x, world.gravity.y, world.gravity.z, bodyCount, colliderCount, pairCap, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(colGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            ctx.bindComputePipeline(pNarrowphase!!)
            ctx.bindComputeGroup(0, bg)
            writePush4f(dtSeconds, world.gravity.x, world.gravity.y, world.gravity.z, bodyCount, colliderCount, pairCap, manifoldCap)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(pairGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            recordGraphColoring(ctx, bg, dtSeconds, bodyCount, manifoldGroups)
            ctx.bindComputePipeline(pSolvePositionExport!!)
            ctx.bindComputeGroup(0, bg)
            writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 3, 0, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(bodyGroups, 1, 1)
            ctx.endComputePass()
            ctx.flushAndWaitCompute()
            syncBodiesFromExport(ctx, bodies)

            for (iter in 0 until velIters) {
                for (joint in world.joints) joint.solveVelocityConstraints(dtSeconds)
                syncBodiesToGpu(ctx, bodies)
                ctx.beginComputePass("box3d-vel")
                ctx.bindComputePipeline(pSolveVelocity!!)
                ctx.bindComputeGroup(0, bg)
                for (c in 0 until COLOR_ROUNDS) {
                    writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 2, c, 0, 0)
                    ctx.pushComputeConstants(0, pushBytes)
                    ctx.dispatchCompute(manifoldGroups, 1, 1)
                    ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                }
                writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 3, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(manifoldGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 4, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(bodyGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                ctx.bindComputePipeline(pSolvePositionExport!!)
                ctx.bindComputeGroup(0, bg)
                writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 3, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(bodyGroups, 1, 1)
                ctx.endComputePass()
                ctx.flushAndWaitCompute()
                syncBodiesFromExport(ctx, bodies)
            }

            ctx.beginComputePass("box3d-pass5")
            ctx.bindComputePipeline(pIntegratePositions!!)
            ctx.bindComputeGroup(0, bg)
            writePush4f(dtSeconds, world.gravity.x, world.gravity.y, world.gravity.z, bodyCount, colliderCount, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(bodyGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
            ctx.bindComputePipeline(pSolvePositionExport!!)
            ctx.bindComputeGroup(0, bg)
            writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 3, 0, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(bodyGroups, 1, 1)
            ctx.endComputePass()
            ctx.flushAndWaitCompute()
            syncBodiesFromExport(ctx, bodies)

            for (iter in 0 until posIters) {
                for (joint in world.joints) joint.solvePositionConstraints()
                syncBodiesToGpu(ctx, bodies)
                ctx.beginComputePass("box3d-pos")
                ctx.bindComputePipeline(pSolvePositionExport!!)
                ctx.bindComputeGroup(0, bg)
                for (c in 0 until COLOR_ROUNDS) {
                    writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 0, c, 0, 0)
                    ctx.pushComputeConstants(0, pushBytes)
                    ctx.dispatchCompute(manifoldGroups, 1, 1)
                    ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                }
                writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 1, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(manifoldGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 2, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(bodyGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                writePush2f(dtSeconds, 0f, bodyCount, manifoldCap, 3, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(bodyGroups, 1, 1)
                ctx.endComputePass()
                ctx.flushAndWaitCompute()
                syncBodiesFromExport(ctx, bodies)
            }

            readbackAndFinish(ctx, world, bodies, colliders)
        }
    }

    private fun recordGraphColoring(
        ctx: VKContext,
        bg: VKBindGroup,
        dt: Float,
        bodyCount: Int,
        manifoldGroups: Int
    ) {
        ctx.bindComputePipeline(pSolveVelocity!!)
        ctx.bindComputeGroup(0, bg)
        for (c in 0 until COLOR_ROUNDS) {
            writePush2f(dt, 0f, bodyCount, manifoldCap, 0, c, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(manifoldGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            writePush2f(dt, 0f, bodyCount, manifoldCap, 1, c, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(manifoldGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            ctx.fillBuffer(bufScratch!!, 0L, bodyCap.toLong() * 32L, 0)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.TRANSFER_WRITE_TO_SHADER_READ)
        }
    }

    private fun ensureCapacity(ctx: VKContext, bodyCount: Int, colliderCount: Int) {
        val neededBodies = nextPow2(bodyCount.coerceAtLeast(64))
        val neededColliders = nextPow2(colliderCount.coerceAtLeast(64))
        val neededPairs = (neededColliders * 16).coerceIn(1024, 65536)
        val neededManifolds = (neededColliders * 8).coerceIn(512, 32768)

        if (neededBodies <= bodyCap && neededColliders <= colliderCap &&
            neededPairs <= pairCap && neededManifolds <= manifoldCap && sharedBindGroup != null
        ) {
            return
        }

        destroyBuffers(ctx)
        bodyCap = neededBodies
        colliderCap = neededColliders
        pairCap = neededPairs
        manifoldCap = neededManifolds

        val usage = setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_SRC, VKBufferUsage.COPY_DST)
        bufBodies = ctx.createBuffer(VKBufferDescriptor(bodyCap.toLong() * 112L, usage))
        bufFlags = ctx.createBuffer(VKBufferDescriptor(bodyCap.toLong() * 4L, usage))
        bufColliders = ctx.createBuffer(VKBufferDescriptor(colliderCap.toLong() * 112L, usage))
        bufPairs = ctx.createBuffer(VKBufferDescriptor(16L + pairCap.toLong() * 8L, usage))
        bufManifolds = ctx.createBuffer(VKBufferDescriptor(16L + manifoldCap.toLong() * 336L, usage))
        bufScratch = ctx.createBuffer(VKBufferDescriptor(bodyCap.toLong() * 32L, usage))
        bufExport = ctx.createBuffer(VKBufferDescriptor(bodyCap.toLong() * 64L, usage))

        sharedBindGroup = ctx.createBindGroup(
            VKBindGroupDescriptor(
                listOf(
                    VKBindGroupEntry(0, buffer = bufBodies),
                    VKBindGroupEntry(1, buffer = bufFlags),
                    VKBindGroupEntry(2, buffer = bufColliders),
                    VKBindGroupEntry(3, buffer = bufPairs),
                    VKBindGroupEntry(4, buffer = bufManifolds),
                    VKBindGroupEntry(5, buffer = bufScratch),
                    VKBindGroupEntry(6, buffer = bufExport)
                )
            )
        )
    }

    private fun uploadSceneBuffers(
        ctx: VKContext,
        bodies: List<RigidBody3D>,
        colliders: List<Pair<Int, Collider3D>>
    ) {
        syncBodiesToGpu(ctx, bodies)

        val flagBytes = ByteArray(bodies.size * 4)
        for (i in bodies.indices) {
            val b = bodies[i]
            val typeBits = when (b.type) {
                BodyType3D.STATIC -> 0
                BodyType3D.KINEMATIC -> 1
                BodyType3D.DYNAMIC -> 2
            }
            val flags = typeBits or
                (if (b.isAwake) 4 else 0) or
                (if (b.lockTranslationsX) 8 else 0) or
                (if (b.lockTranslationsY) 16 else 0) or
                (if (b.lockTranslationsZ) 32 else 0) or
                (if (b.lockRotationsX) 64 else 0) or
                (if (b.lockRotationsY) 128 else 0) or
                (if (b.lockRotationsZ) 256 else 0)
            writeIntLE(flagBytes, i * 4, flags)
        }
        ctx.writeBuffer(bufFlags!!, flagBytes)

        val colBytes = ByteArray(colliders.size * 112)
        for (i in colliders.indices) {
            val (bodyIdx, col) = colliders[i]
            val base = i * 112
            val shape = col.shape
            val shapeType = when (shape.type) {
                ShapeType3D.BOX -> 0
                ShapeType3D.SPHERE -> 1
                ShapeType3D.CAPSULE -> 2
                ShapeType3D.CYLINDER -> 3
                else -> 0
            }
            writeIntLE(colBytes, base + 0, bodyIdx)
            writeIntLE(colBytes, base + 4, shapeType)
            writeIntLE(colBytes, base + 8, col.collisionGroups)
            writeIntLE(colBytes, base + 12, col.solverGroups)
            writeIntLE(colBytes, base + 16, if (col.isSensor) 1 else 0)
            writeFloatLE(colBytes, base + 32, col.localTransform.position.x)
            writeFloatLE(colBytes, base + 36, col.localTransform.position.y)
            writeFloatLE(colBytes, base + 40, col.localTransform.position.z)
            writeFloatLE(colBytes, base + 44, col.friction)
            writeFloatLE(colBytes, base + 48, col.localTransform.rotation.x)
            writeFloatLE(colBytes, base + 52, col.localTransform.rotation.y)
            writeFloatLE(colBytes, base + 56, col.localTransform.rotation.z)
            writeFloatLE(colBytes, base + 60, col.localTransform.rotation.w)

            when (shape) {
                is BoxShape3D -> {
                    writeFloatLE(colBytes, base + 64, shape.halfExtents.x)
                    writeFloatLE(colBytes, base + 68, shape.halfExtents.y)
                    writeFloatLE(colBytes, base + 72, shape.halfExtents.z)
                }
                is SphereShape3D -> {
                    writeFloatLE(colBytes, base + 64, shape.radius)
                }
                is CapsuleShape3D -> {
                    writeFloatLE(colBytes, base + 64, shape.radius)
                    writeFloatLE(colBytes, base + 68, shape.halfHeight)
                }
                is CylinderShape3D -> {
                    writeFloatLE(colBytes, base + 64, shape.radius)
                    writeFloatLE(colBytes, base + 68, shape.halfHeight)
                }
            }
            writeFloatLE(colBytes, base + 76, col.restitution)
        }
        ctx.writeBuffer(bufColliders!!, colBytes)
    }

    private fun syncBodiesToGpu(ctx: VKContext, bodies: List<RigidBody3D>) {
        val bodyFloats = FloatArray(bodies.size * 28)
        for (i in bodies.indices) {
            val b = bodies[i]
            val o = i * 28
            bodyFloats[o + 0] = b.transform.position.x
            bodyFloats[o + 1] = b.transform.position.y
            bodyFloats[o + 2] = b.transform.position.z
            bodyFloats[o + 3] = b.invMass
            bodyFloats[o + 4] = b.transform.rotation.x
            bodyFloats[o + 5] = b.transform.rotation.y
            bodyFloats[o + 6] = b.transform.rotation.z
            bodyFloats[o + 7] = b.transform.rotation.w
            bodyFloats[o + 8] = b.linearVelocity.x
            bodyFloats[o + 9] = b.linearVelocity.y
            bodyFloats[o + 10] = b.linearVelocity.z
            bodyFloats[o + 11] = b.linearDamping
            bodyFloats[o + 12] = b.angularVelocity.x
            bodyFloats[o + 13] = b.angularVelocity.y
            bodyFloats[o + 14] = b.angularVelocity.z
            bodyFloats[o + 15] = b.angularDamping
            bodyFloats[o + 16] = b.forceAccumulator.x
            bodyFloats[o + 17] = b.forceAccumulator.y
            bodyFloats[o + 18] = b.forceAccumulator.z
            bodyFloats[o + 19] = b.gravityScale
            bodyFloats[o + 20] = b.torqueAccumulator.x
            bodyFloats[o + 21] = b.torqueAccumulator.y
            bodyFloats[o + 22] = b.torqueAccumulator.z
            bodyFloats[o + 23] = 0f
            bodyFloats[o + 24] = b.invPrincipalInertia.x
            bodyFloats[o + 25] = b.invPrincipalInertia.y
            bodyFloats[o + 26] = b.invPrincipalInertia.z
            bodyFloats[o + 27] = 0f
        }
        ctx.writeBuffer(bufBodies!!, bodyFloats)
    }

    private fun syncBodiesFromExport(ctx: VKContext, bodies: List<RigidBody3D>) {
        val exported = ctx.readBufferFloats(bufExport!!, 0L, bodies.size * 16)
        for (i in bodies.indices) {
            val b = bodies[i]
            val o = i * 16
            b.transform.position.set(exported[o + 0], exported[o + 1], exported[o + 2])
            b.transform.rotation.set(exported[o + 3], exported[o + 4], exported[o + 5], exported[o + 6])
            b.linearVelocity.set(exported[o + 7], exported[o + 8], exported[o + 9])
            b.angularVelocity.set(exported[o + 10], exported[o + 11], exported[o + 12])
        }
    }

    private fun readbackAndFinish(
        ctx: VKContext,
        world: World3D,
        bodies: List<RigidBody3D>,
        colliders: List<Pair<Int, Collider3D>>
    ) {
        syncBodiesFromExport(ctx, bodies)
        for (b in bodies) {
            b.forceAccumulator.set(0f, 0f, 0f)
            b.torqueAccumulator.set(0f, 0f, 0f)
            b.notifyTransformUpdated()
        }

        val manifoldsOut = world.internalManifoldsMutable()
        manifoldsOut.clear()
        val headerInts = ctx.readBufferInts(bufManifolds!!, 0L, 4)
        val mCount = min(headerInts[0].coerceAtLeast(0), manifoldCap)
        if (mCount > 0) {
            val raw = ctx.readBufferBytes(bufManifolds!!, 16L, mCount * 336)
            for (i in 0 until mCount) {
                val base = i * 336
                val colAIdx = readIntLE(raw, base + 8)
                val colBIdx = readIntLE(raw, base + 12)
                if (colAIdx !in colliders.indices || colBIdx !in colliders.indices) continue
                val nx = Float.fromBits(readIntLE(raw, base + 16))
                val ny = Float.fromBits(readIntLE(raw, base + 20))
                val nz = Float.fromBits(readIntLE(raw, base + 24))
                val ptCount = readIntLE(raw, base + 36).coerceIn(0, 4)
                val pts = ArrayList<ContactPoint3D>(ptCount)
                for (p in 0 until ptCount) {
                    val pOff = base + 80 + p * 64
                    val wx = Float.fromBits(readIntLE(raw, pOff + 0))
                    val wy = Float.fromBits(readIntLE(raw, pOff + 4))
                    val wz = Float.fromBits(readIntLE(raw, pOff + 8))
                    val depth = Float.fromBits(readIntLE(raw, pOff + 12))
                    val jn = Float.fromBits(readIntLE(raw, pOff + 16))
                    val jt1 = Float.fromBits(readIntLE(raw, pOff + 20))
                    val jt2 = Float.fromBits(readIntLE(raw, pOff + 24))
                    val nVec = Vec3(nx, ny, nz)
                    val wp = Vec3(wx, wy, wz)
                    pts.add(
                        ContactPoint3D(
                            worldPointA = wp + nVec * (0.5f * depth),
                            worldPointB = wp - nVec * (0.5f * depth),
                            penetrationDepth = depth,
                            normalImpulse = jn,
                            tangentImpulse1 = jt1,
                            tangentImpulse2 = jt2
                        )
                    )
                }
                manifoldsOut.add(
                    ContactManifold3D(
                        colliderA = colliders[colAIdx].second,
                        colliderB = colliders[colBIdx].second,
                        normal = Vec3(nx, ny, nz),
                        points = pts
                    )
                )
            }
        }
    }

    private fun writePush4f(
        f0: Float, f1: Float, f2: Float, f3: Float,
        u4: Int, u5: Int, u6: Int, u7: Int
    ) {
        writeFloatLE(pushBytes, 0, f0)
        writeFloatLE(pushBytes, 4, f1)
        writeFloatLE(pushBytes, 8, f2)
        writeFloatLE(pushBytes, 12, f3)
        writeIntLE(pushBytes, 16, u4)
        writeIntLE(pushBytes, 20, u5)
        writeIntLE(pushBytes, 24, u6)
        writeIntLE(pushBytes, 28, u7)
    }

    private fun writePush2f(
        f0: Float, f1: Float,
        u2: Int, u3: Int, u4: Int, u5: Int, u6: Int, u7: Int
    ) {
        writeFloatLE(pushBytes, 0, f0)
        writeFloatLE(pushBytes, 4, f1)
        writeIntLE(pushBytes, 8, u2)
        writeIntLE(pushBytes, 12, u3)
        writeIntLE(pushBytes, 16, u4)
        writeIntLE(pushBytes, 20, u5)
        writeIntLE(pushBytes, 24, u6)
        writeIntLE(pushBytes, 28, u7)
    }

    private fun destroyBuffers(ctx: VKContext) {
        sharedBindGroup?.let { ctx.destroyBindGroup(it) }; sharedBindGroup = null
        bufBodies?.let { ctx.destroyBuffer(it) }; bufBodies = null
        bufFlags?.let { ctx.destroyBuffer(it) }; bufFlags = null
        bufColliders?.let { ctx.destroyBuffer(it) }; bufColliders = null
        bufPairs?.let { ctx.destroyBuffer(it) }; bufPairs = null
        bufManifolds?.let { ctx.destroyBuffer(it) }; bufManifolds = null
        bufScratch?.let { ctx.destroyBuffer(it) }; bufScratch = null
        bufExport?.let { ctx.destroyBuffer(it) }; bufExport = null
        bodyCap = 0
        colliderCap = 0
        pairCap = 0
        manifoldCap = 0
    }

    override fun dispose() {
        if (disposed) return
        disposed = true
        val ctx = vkContext ?: return
        try {
            destroyBuffers(ctx)
            pIntegrateForces?.let { ctx.destroyComputePipeline(it) }
            pBroadphase?.let { ctx.destroyComputePipeline(it) }
            pNarrowphase?.let { ctx.destroyComputePipeline(it) }
            pSolveVelocity?.let { ctx.destroyComputePipeline(it) }
            pIntegratePositions?.let { ctx.destroyComputePipeline(it) }
            pSolvePositionExport?.let { ctx.destroyComputePipeline(it) }
            for (mod in shaderModules) ctx.destroyShaderModule(mod)
            shaderModules.clear()
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (_: Exception) {
            // Continue closing context if resource destruction partially failed.
        }
        closeContext(ctx)
    }

    private fun closeContext(ctx: VKContext) {
        try {
            (ctx as? AutoCloseable)?.close()
        } catch (e: CancellationException) {
            throw e
        } catch (err: Error) {
            throw err
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val COLOR_ROUNDS = 16

        private fun nextPow2(v: Int): Int {
            var n = 1
            while (n < v) n = n shl 1
            return n
        }

        private fun writeFloatLE(dst: ByteArray, off: Int, value: Float) {
            writeIntLE(dst, off, value.toRawBits())
        }

        private fun writeIntLE(dst: ByteArray, off: Int, value: Int) {
            dst[off] = (value and 0xFF).toByte()
            dst[off + 1] = ((value ushr 8) and 0xFF).toByte()
            dst[off + 2] = ((value ushr 16) and 0xFF).toByte()
            dst[off + 3] = ((value ushr 24) and 0xFF).toByte()
        }

        private fun readIntLE(src: ByteArray, off: Int): Int =
            (src[off].toInt() and 0xFF) or
                ((src[off + 1].toInt() and 0xFF) shl 8) or
                ((src[off + 2].toInt() and 0xFF) shl 16) or
                ((src[off + 3].toInt() and 0xFF) shl 24)
    }
}
