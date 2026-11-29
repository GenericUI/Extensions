package com.nexustools.genericui.ext.box3d

import com.nexustools.genericui.ext.gpu.GpuExecutionMode

/**
 * Pluggable 3D physics simulation solver backend for [World3D].
 */
interface Physics3DSolverBackend {
    val executionMode: GpuExecutionMode

    fun step(world: World3D, dtSeconds: Float)

    fun dispose() {}
}
