package com.nexustools.genericui.ext.box2d

import com.nexustools.genericui.ext.gpu.GpuExecutionMode

/**
 * Pluggable 2D physics simulation solver backend for [World2D].
 */
interface Physics2DSolverBackend {
    val executionMode: GpuExecutionMode

    fun step(
        world: World2D,
        timeStepSeconds: Float,
        velocityIterations: Int,
        positionIterations: Int
    )

    fun dispose() {}
}
