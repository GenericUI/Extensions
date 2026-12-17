package com.nexustools.genericui.ext.box2d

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
import kotlin.math.max
import kotlin.math.min

/**
 * Hardware-accelerated Vulkan Compute [Physics2DSolverBackend] executing the 6-pass GLSL 450
 * rigid-body solver pipeline (`integrate_forces_aabb`, `broadphase`, `narrowphase`,
 * `solve_velocity`, `integrate_positions`, `solve_position_and_export`) over SoA/aligned `std430` SSBOs.
 *
 * Automatically falls back to [SoftwareVulkanComputeContext] / [CpuBox2DBackend] when hardware
 * Vulkan or runtime SPIR-V compilation is unavailable or when [World2DConfig.forceSoftware] is set.
 */
class VulkanComputeBox2DBackend(
    private val config: World2DConfig
) : Physics2DSolverBackend {

    private val cpuFallback = CpuBox2DBackend()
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
    private var fixtureCap = 0
    private var pairCap = 0
    private var manifoldCap = 0

    private var bufBodies: VKBuffer? = null
    private var bufFlags: VKBuffer? = null
    private var bufFixtures: VKBuffer? = null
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
            "box2d_integrate_forces_aabb" to Box2DComputeShaders.INTEGRATE_FORCES_AABB_GLSL,
            "box2d_broadphase" to Box2DComputeShaders.BROADPHASE_GLSL,
            "box2d_narrowphase" to Box2DComputeShaders.NARROWPHASE_GLSL,
            "box2d_solve_velocity" to Box2DComputeShaders.SOLVE_VELOCITY_GLSL,
            "box2d_integrate_positions" to Box2DComputeShaders.INTEGRATE_POSITIONS_GLSL,
            "box2d_solve_position_export" to Box2DComputeShaders.SOLVE_POSITION_EXPORT_GLSL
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

    override fun step(
        world: World2D,
        timeStepSeconds: Float,
        velocityIterations: Int,
        positionIterations: Int
    ) {
        val dt = timeStepSeconds.coerceIn(0f, 0.1f)
        if (dt <= 0f) return

        val bodies = world.bodies
        if (bodies.isEmpty()) return

        if (!useGpuPipeline || vkContext == null || bodies.size < config.gpuBodyThreshold) {
            cpuFallback.step(world, dt, velocityIterations, positionIterations)
            return
        }

        // Flatten fixtures (ChainShape2D segments expand to EDGE entries)
        val fixtureEntries = ArrayList<FlattenedFixture>(bodies.size * 2)
        for (bodyIdx in bodies.indices) {
            val body = bodies[bodyIdx]
            for (f in body.fixtures) {
                val shape = f.shape
                when (shape) {
                    is ChainShape2D -> {
                        val verts = shape.vertices
                        for (k in 0 until verts.size - 1) {
                            fixtureEntries.add(
                                FlattenedFixture(
                                    bodyIdx = bodyIdx,
                                    fixture = f,
                                    shapeType = SHAPE_EDGE,
                                    edgeV1 = verts[k],
                                    edgeV2 = verts[k + 1],
                                    radius = shape.radius
                                )
                            )
                        }
                    }
                    else -> {
                        val st = when (shape) {
                            is CircleShape2D -> SHAPE_CIRCLE
                            is PolygonShape2D -> SHAPE_POLYGON
                            is EdgeShape2D -> SHAPE_EDGE
                            else -> SHAPE_POLYGON
                        }
                        fixtureEntries.add(
                            FlattenedFixture(
                                bodyIdx = bodyIdx,
                                fixture = f,
                                shapeType = st,
                                edgeV1 = null,
                                edgeV2 = null,
                                radius = shape.radius
                            )
                        )
                    }
                }
            }
        }

        if (fixtureEntries.isEmpty()) {
            cpuFallback.step(world, dt, velocityIterations, positionIterations)
            return
        }

        val ctx = vkContext
        val bodyCount = bodies.size
        val fixtureCount = fixtureEntries.size
        ensureCapacity(ctx, bodyCount, fixtureCount)

        // Upload body SoA + flags + fixture data
        uploadSceneBuffers(ctx, bodies, fixtureEntries)

        val velIters = velocityIterations.coerceAtLeast(1)
        val posIters = positionIterations.coerceAtLeast(1)
        val bg = sharedBindGroup!!
        val bodyGroups = (bodyCount + 63) / 64
        val fixGroups = (fixtureCount + 63) / 64
        val maxDispatchUnits = max(bodyCount, fixtureCount)
        val pass1Groups = (maxDispatchUnits + 63) / 64
        val pairGroups = (pairCap + 63) / 64
        val manifoldGroups = (manifoldCap + 63) / 64
        val hasJoints = world.joints.isNotEmpty()

        if (!hasJoints) {
            // Pure single-submission 6-pass Vulkan compute step
            ctx.beginComputePass("box2d-6pass-step")
            ctx.fillBuffer(bufScratch!!, 0L, bodyCap.toLong() * 16L, 0)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.TRANSFER_WRITE_TO_SHADER_READ)

            // Pass 1: integrate_forces_aabb
            ctx.bindComputePipeline(pIntegrateForces!!)
            ctx.bindComputeGroup(0, bg)
            writePush(dt, world.gravity.x, world.gravity.y, bodyCount, fixtureCount, 0, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(pass1Groups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            // Pass 2: broadphase
            ctx.bindComputePipeline(pBroadphase!!)
            ctx.bindComputeGroup(0, bg)
            writePush(dt, world.gravity.x, world.gravity.y, bodyCount, fixtureCount, pairCap, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(fixGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            // Pass 3: narrowphase
            ctx.bindComputePipeline(pNarrowphase!!)
            ctx.bindComputeGroup(0, bg)
            writePush(dt, world.gravity.x, world.gravity.y, bodyCount, fixtureCount, pairCap, manifoldCap, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(pairGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            // Pass 4: solve_velocity (Luby coloring + Gauss-Seidel/Jacobi)
            recordGraphColoring(ctx, bg, dt, bodyCount, manifoldGroups)
            ctx.bindComputePipeline(pSolveVelocity!!)
            ctx.bindComputeGroup(0, bg)
            for (iter in 0 until velIters) {
                for (c in 0 until COLOR_ROUNDS) {
                    writePush(dt, 0f, bodyCount, manifoldCap, 2, c, 0, 0)
                    ctx.pushComputeConstants(0, pushBytes)
                    ctx.dispatchCompute(manifoldGroups, 1, 1)
                    ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                }
                writePush(dt, 0f, bodyCount, manifoldCap, 3, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(manifoldGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

                writePush(dt, 0f, bodyCount, manifoldCap, 4, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(bodyGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
            }

            // Pass 5: integrate_positions
            ctx.bindComputePipeline(pIntegratePositions!!)
            ctx.bindComputeGroup(0, bg)
            writePush(dt, world.gravity.x, world.gravity.y, bodyCount, fixtureCount, 0, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(bodyGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            // Pass 6: solve_position_and_export
            ctx.bindComputePipeline(pSolvePositionExport!!)
            ctx.bindComputeGroup(0, bg)
            for (iter in 0 until posIters) {
                for (c in 0 until COLOR_ROUNDS) {
                    writePush(dt, 0f, bodyCount, manifoldCap, 0, c, 0, 0)
                    ctx.pushComputeConstants(0, pushBytes)
                    ctx.dispatchCompute(manifoldGroups, 1, 1)
                    ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                }
                writePush(dt, 0f, bodyCount, manifoldCap, 1, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(manifoldGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

                writePush(dt, 0f, bodyCount, manifoldCap, 2, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(bodyGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
            }

            // Export final poses + velocities
            writePush(dt, 0f, bodyCount, manifoldCap, 3, 0, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(bodyGroups, 1, 1)
            ctx.endComputePass()
            ctx.flushAndWaitCompute()

            readbackPosesAndFinish(ctx, world, bodies, fixtureEntries)
        } else {
            // Hybrid joint-aware stepping: GPU Pass 1-3 -> CPU joints + GPU Pass 4 -> GPU Pass 5 -> CPU joint pos + GPU Pass 6
            ctx.beginComputePass("box2d-pass1-3")
            ctx.fillBuffer(bufScratch!!, 0L, bodyCap.toLong() * 16L, 0)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.TRANSFER_WRITE_TO_SHADER_READ)
            ctx.bindComputePipeline(pIntegrateForces!!)
            ctx.bindComputeGroup(0, bg)
            writePush(dt, world.gravity.x, world.gravity.y, bodyCount, fixtureCount, 0, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(pass1Groups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            ctx.bindComputePipeline(pBroadphase!!)
            ctx.bindComputeGroup(0, bg)
            writePush(dt, world.gravity.x, world.gravity.y, bodyCount, fixtureCount, pairCap, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(fixGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            ctx.bindComputePipeline(pNarrowphase!!)
            ctx.bindComputeGroup(0, bg)
            writePush(dt, world.gravity.x, world.gravity.y, bodyCount, fixtureCount, pairCap, manifoldCap, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(pairGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            recordGraphColoring(ctx, bg, dt, bodyCount, manifoldGroups)
            writePush(dt, 0f, bodyCount, manifoldCap, 3, 0, 0, 0)
            ctx.bindComputePipeline(pSolvePositionExport!!)
            ctx.bindComputeGroup(0, bg)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(bodyGroups, 1, 1)
            ctx.endComputePass()
            ctx.flushAndWaitCompute()

            syncBodiesFromExport(ctx, bodies)

            for (iter in 0 until velIters) {
                for (joint in world.joints) {
                    joint.solveVelocityConstraints(dt)
                }
                syncBodiesToGpu(ctx, bodies)
                ctx.beginComputePass("box2d-vel-iter")
                ctx.bindComputePipeline(pSolveVelocity!!)
                ctx.bindComputeGroup(0, bg)
                for (c in 0 until COLOR_ROUNDS) {
                    writePush(dt, 0f, bodyCount, manifoldCap, 2, c, 0, 0)
                    ctx.pushComputeConstants(0, pushBytes)
                    ctx.dispatchCompute(manifoldGroups, 1, 1)
                    ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                }
                writePush(dt, 0f, bodyCount, manifoldCap, 3, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(manifoldGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                writePush(dt, 0f, bodyCount, manifoldCap, 4, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(bodyGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                ctx.bindComputePipeline(pSolvePositionExport!!)
                ctx.bindComputeGroup(0, bg)
                writePush(dt, 0f, bodyCount, manifoldCap, 3, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(bodyGroups, 1, 1)
                ctx.endComputePass()
                ctx.flushAndWaitCompute()
                syncBodiesFromExport(ctx, bodies)
            }

            ctx.beginComputePass("box2d-pass5")
            ctx.bindComputePipeline(pIntegratePositions!!)
            ctx.bindComputeGroup(0, bg)
            writePush(dt, world.gravity.x, world.gravity.y, bodyCount, fixtureCount, 0, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(bodyGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
            ctx.bindComputePipeline(pSolvePositionExport!!)
            ctx.bindComputeGroup(0, bg)
            writePush(dt, 0f, bodyCount, manifoldCap, 3, 0, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(bodyGroups, 1, 1)
            ctx.endComputePass()
            ctx.flushAndWaitCompute()
            syncBodiesFromExport(ctx, bodies)

            for (iter in 0 until posIters) {
                for (joint in world.joints) {
                    joint.solvePositionConstraints()
                }
                syncBodiesToGpu(ctx, bodies)
                ctx.beginComputePass("box2d-pos-iter")
                ctx.bindComputePipeline(pSolvePositionExport!!)
                ctx.bindComputeGroup(0, bg)
                for (c in 0 until COLOR_ROUNDS) {
                    writePush(dt, 0f, bodyCount, manifoldCap, 0, c, 0, 0)
                    ctx.pushComputeConstants(0, pushBytes)
                    ctx.dispatchCompute(manifoldGroups, 1, 1)
                    ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                }
                writePush(dt, 0f, bodyCount, manifoldCap, 1, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(manifoldGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                writePush(dt, 0f, bodyCount, manifoldCap, 2, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(bodyGroups, 1, 1)
                ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)
                writePush(dt, 0f, bodyCount, manifoldCap, 3, 0, 0, 0)
                ctx.pushComputeConstants(0, pushBytes)
                ctx.dispatchCompute(bodyGroups, 1, 1)
                ctx.endComputePass()
                ctx.flushAndWaitCompute()
                syncBodiesFromExport(ctx, bodies)
            }

            readbackPosesAndFinish(ctx, world, bodies, fixtureEntries)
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
            writePush(dt, 0f, bodyCount, manifoldCap, 0, c, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(manifoldGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            writePush(dt, 0f, bodyCount, manifoldCap, 1, c, 0, 0)
            ctx.pushComputeConstants(0, pushBytes)
            ctx.dispatchCompute(manifoldGroups, 1, 1)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.SHADER_WRITE_TO_SHADER_READ)

            ctx.fillBuffer(bufScratch!!, 0L, bodyCap.toLong() * 16L, 0)
            ctx.computeMemoryBarrier(VKMemoryBarrierScope.TRANSFER_WRITE_TO_SHADER_READ)
        }
    }

    private fun ensureCapacity(ctx: VKContext, bodyCount: Int, fixtureCount: Int) {
        val neededBodies = nextPow2(bodyCount.coerceAtLeast(64))
        val neededFixtures = nextPow2(fixtureCount.coerceAtLeast(64))
        val neededPairs = (neededFixtures * 16).coerceIn(1024, 65536)
        val neededManifolds = (neededFixtures * 8).coerceIn(512, 32768)

        if (neededBodies <= bodyCap && neededFixtures <= fixtureCap &&
            neededPairs <= pairCap && neededManifolds <= manifoldCap && sharedBindGroup != null
        ) {
            return
        }

        destroyBuffers(ctx)

        bodyCap = neededBodies
        fixtureCap = neededFixtures
        pairCap = neededPairs
        manifoldCap = neededManifolds

        val usage = setOf(VKBufferUsage.STORAGE, VKBufferUsage.COPY_SRC, VKBufferUsage.COPY_DST)
        bufBodies = ctx.createBuffer(VKBufferDescriptor(bodyCap.toLong() * 64L, usage))
        bufFlags = ctx.createBuffer(VKBufferDescriptor(bodyCap.toLong() * 4L, usage))
        bufFixtures = ctx.createBuffer(VKBufferDescriptor(fixtureCap.toLong() * 320L, usage))
        bufPairs = ctx.createBuffer(VKBufferDescriptor(16L + pairCap.toLong() * 8L, usage))
        bufManifolds = ctx.createBuffer(VKBufferDescriptor(16L + manifoldCap.toLong() * 128L, usage))
        bufScratch = ctx.createBuffer(VKBufferDescriptor(bodyCap.toLong() * 16L, usage))
        bufExport = ctx.createBuffer(VKBufferDescriptor(bodyCap.toLong() * 24L, usage))

        sharedBindGroup = ctx.createBindGroup(
            VKBindGroupDescriptor(
                listOf(
                    VKBindGroupEntry(0, buffer = bufBodies),
                    VKBindGroupEntry(1, buffer = bufFlags),
                    VKBindGroupEntry(2, buffer = bufFixtures),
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
        bodies: List<Body2D>,
        fixtures: List<FlattenedFixture>
    ) {
        syncBodiesToGpu(ctx, bodies)

        val flagBytes = ByteArray(bodies.size * 4)
        for (i in bodies.indices) {
            val b = bodies[i]
            val typeBits = when (b.type) {
                BodyType2D.STATIC -> 0
                BodyType2D.KINEMATIC -> 1
                BodyType2D.DYNAMIC -> 2
            }
            val flags = typeBits or
                (if (b.isAwake) 4 else 0) or
                (if (b.isEnabled) 8 else 0) or
                (if (b.isFixedRotation) 16 else 0)
            writeIntLE(flagBytes, i * 4, flags)
        }
        ctx.writeBuffer(bufFlags!!, flagBytes)

        val fixBytes = ByteArray(fixtures.size * 320)
        for (i in fixtures.indices) {
            val ff = fixtures[i]
            val f = ff.fixture
            val base = i * 320
            writeIntLE(fixBytes, base + 0, ff.bodyIdx)
            writeIntLE(fixBytes, base + 4, ff.shapeType)
            writeIntLE(fixBytes, base + 8, f.categoryBits)
            writeIntLE(fixBytes, base + 12, f.maskBits)
            writeIntLE(fixBytes, base + 16, f.groupIndex)
            writeIntLE(fixBytes, base + 20, if (f.isSensor) 1 else 0)

            val shape = f.shape
            when (ff.shapeType) {
                SHAPE_CIRCLE -> {
                    val circle = shape as CircleShape2D
                    writeIntLE(fixBytes, base + 24, 1)
                    writeFloatLE(fixBytes, base + 28, circle.radius)
                    writeFloatLE(fixBytes, base + 64, circle.p.x)
                    writeFloatLE(fixBytes, base + 68, circle.p.y)
                }
                SHAPE_POLYGON -> {
                    val poly = shape as PolygonShape2D
                    val vc = min(16, poly.vertices.size)
                    writeIntLE(fixBytes, base + 24, vc)
                    writeFloatLE(fixBytes, base + 28, 0f)
                    for (k in 0 until vc) {
                        val v = poly.vertices[k]
                        val n = poly.normals[k]
                        writeFloatLE(fixBytes, base + 64 + k * 8, v.x)
                        writeFloatLE(fixBytes, base + 68 + k * 8, v.y)
                        writeFloatLE(fixBytes, base + 192 + k * 8, n.x)
                        writeFloatLE(fixBytes, base + 196 + k * 8, n.y)
                    }
                }
                else -> {
                    val v1 = ff.edgeV1 ?: (shape as EdgeShape2D).vertex1
                    val v2 = ff.edgeV2 ?: (shape as EdgeShape2D).vertex2
                    val e = v2 - v1
                    val n = Vec2(e.y, -e.x)
                    n.normalize()
                    writeIntLE(fixBytes, base + 24, 2)
                    writeFloatLE(fixBytes, base + 28, ff.radius)
                    writeFloatLE(fixBytes, base + 64, v1.x)
                    writeFloatLE(fixBytes, base + 68, v1.y)
                    writeFloatLE(fixBytes, base + 72, v2.x)
                    writeFloatLE(fixBytes, base + 76, v2.y)
                    writeFloatLE(fixBytes, base + 192, n.x)
                    writeFloatLE(fixBytes, base + 196, n.y)
                    writeFloatLE(fixBytes, base + 200, -n.x)
                    writeFloatLE(fixBytes, base + 204, -n.y)
                }
            }
            writeFloatLE(fixBytes, base + 32, f.friction)
            writeFloatLE(fixBytes, base + 36, f.restitution)
        }
        ctx.writeBuffer(bufFixtures!!, fixBytes)
    }

    private fun syncBodiesToGpu(ctx: VKContext, bodies: List<Body2D>) {
        val bodyFloats = FloatArray(bodies.size * 16)
        for (i in bodies.indices) {
            val b = bodies[i]
            val o = i * 16
            bodyFloats[o + 0] = b.position.x
            bodyFloats[o + 1] = b.position.y
            bodyFloats[o + 2] = b.angle
            bodyFloats[o + 3] = b.invMass
            bodyFloats[o + 4] = b.linearVelocity.x
            bodyFloats[o + 5] = b.linearVelocity.y
            bodyFloats[o + 6] = b.angularVelocity
            bodyFloats[o + 7] = b.invInertia
            bodyFloats[o + 8] = b.force.x
            bodyFloats[o + 9] = b.force.y
            bodyFloats[o + 10] = b.torque
            bodyFloats[o + 11] = b.gravityScale
            bodyFloats[o + 12] = b.linearDamping
            bodyFloats[o + 13] = b.angularDamping
            bodyFloats[o + 14] = b.localCenter.x
            bodyFloats[o + 15] = b.localCenter.y
        }
        ctx.writeBuffer(bufBodies!!, bodyFloats)
    }

    private fun syncBodiesFromExport(ctx: VKContext, bodies: List<Body2D>) {
        val exported = ctx.readBufferFloats(bufExport!!, 0L, bodies.size * 6)
        for (i in bodies.indices) {
            val b = bodies[i]
            val o = i * 6
            b.setTransform(Vec2(exported[o + 0], exported[o + 1]), exported[o + 2])
            b.linearVelocity.set(exported[o + 3], exported[o + 4])
            b.angularVelocity = exported[o + 5]
        }
    }

    private fun readbackPosesAndFinish(
        ctx: VKContext,
        world: World2D,
        bodies: List<Body2D>,
        fixtures: List<FlattenedFixture>
    ) {
        syncBodiesFromExport(ctx, bodies)
        for (b in bodies) {
            b.force.setZero()
            b.torque = 0f
            for (f in b.fixtures) {
                f.updateAABB()
            }
        }

        val contactsOut = world.internalContactsMutable()
        contactsOut.clear()
        val listener = world.contactListener
        if (listener != null) {
            val headerInts = ctx.readBufferInts(bufManifolds!!, 0L, 4)
            val mCount = min(headerInts[0].coerceAtLeast(0), manifoldCap)
            if (mCount > 0) {
                val raw = ctx.readBufferBytes(bufManifolds!!, 16L, mCount * 128)
                for (i in 0 until mCount) {
                    val base = i * 128
                    val fixAIdx = readIntLE(raw, base + 8)
                    val fixBIdx = readIntLE(raw, base + 12)
                    if (fixAIdx !in fixtures.indices || fixBIdx !in fixtures.indices) continue
                    val nx = Float.fromBits(readIntLE(raw, base + 16))
                    val ny = Float.fromBits(readIntLE(raw, base + 20))
                    val ptCount = readIntLE(raw, base + 32).coerceIn(0, 2)
                    val isSensor = readIntLE(raw, base + 36) != 0
                    val pts = mutableListOf<Vec2>()
                    var maxDepth = 0f
                    val nImp = FloatArray(2)
                    val tImp = FloatArray(2)
                    for (p in 0 until ptCount) {
                        val pOff = base + 48 + p * 36
                        val px = Float.fromBits(readIntLE(raw, pOff + 0))
                        val py = Float.fromBits(readIntLE(raw, pOff + 4))
                        val depth = Float.fromBits(readIntLE(raw, pOff + 8))
                        nImp[p] = Float.fromBits(readIntLE(raw, pOff + 12))
                        tImp[p] = Float.fromBits(readIntLE(raw, pOff + 16))
                        pts.add(Vec2(px, py))
                        maxDepth = max(maxDepth, depth)
                    }
                    val contact = Contact2D(
                        fixtureA = fixtures[fixAIdx].fixture,
                        fixtureB = fixtures[fixBIdx].fixture,
                        manifold = Manifold2D(normal = Vec2(nx, ny), points = pts, penetrationDepth = maxDepth)
                    )
                    contactsOut.add(contact)
                    listener.beginContact(contact)
                    if (!isSensor) {
                        listener.postSolve(
                            contact,
                            ContactImpulse2D(normalImpulses = nImp, tangentImpulses = tImp, count = ptCount)
                        )
                    }
                }
            }
        }
    }

    private fun writePush(
        f0: Float, f1: Float, f2: Float,
        u3: Int, u4: Int, u5: Int, u6: Int, u7: Int
    ) {
        writeFloatLE(pushBytes, 0, f0)
        writeFloatLE(pushBytes, 4, f1)
        writeFloatLE(pushBytes, 8, f2)
        writeIntLE(pushBytes, 12, u3)
        writeIntLE(pushBytes, 16, u4)
        writeIntLE(pushBytes, 20, u5)
        writeIntLE(pushBytes, 24, u6)
        writeIntLE(pushBytes, 28, u7)
    }

    private fun writePush(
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
        sharedBindGroup?.let { ctx.destroyBindGroup(it) }
        sharedBindGroup = null
        bufBodies?.let { ctx.destroyBuffer(it) }; bufBodies = null
        bufFlags?.let { ctx.destroyBuffer(it) }; bufFlags = null
        bufFixtures?.let { ctx.destroyBuffer(it) }; bufFixtures = null
        bufPairs?.let { ctx.destroyBuffer(it) }; bufPairs = null
        bufManifolds?.let { ctx.destroyBuffer(it) }; bufManifolds = null
        bufScratch?.let { ctx.destroyBuffer(it) }; bufScratch = null
        bufExport?.let { ctx.destroyBuffer(it) }; bufExport = null
        bodyCap = 0
        fixtureCap = 0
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
            for (mod in shaderModules) {
                ctx.destroyShaderModule(mod)
            }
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

    private class FlattenedFixture(
        val bodyIdx: Int,
        val fixture: Fixture2D,
        val shapeType: Int,
        val edgeV1: Vec2?,
        val edgeV2: Vec2?,
        val radius: Float
    )

    companion object {
        private const val SHAPE_CIRCLE = 0
        private const val SHAPE_POLYGON = 1
        private const val SHAPE_EDGE = 2
        private const val COLOR_ROUNDS = 24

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
