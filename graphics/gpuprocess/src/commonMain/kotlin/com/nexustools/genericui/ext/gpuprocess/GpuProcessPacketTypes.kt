package com.nexustools.genericui.ext.gpuprocess

/**
 * Control and event message type identifiers exchanged over `knode:ipc` between GPU clients and
 * the isolated GPU service process.
 */
object GpuProcessPacketTypes {
    const val HELLO: String = "gpu.hello"
    const val READY: String = "gpu.ready"
    const val CONTEXT_CREATE: String = "gpu.context.create"
    const val CONTEXT_DESTROY: String = "gpu.context.destroy"
    const val SURFACE_ALLOC: String = "gpu.surface.alloc"
    const val SURFACE_RESIZE: String = "gpu.surface.resize"
    const val SURFACE_PRESENT: String = "gpu.surface.present"
    const val COMPUTE_DISPATCH: String = "gpu.compute.dispatch"
    const val BUFFER_READBACK: String = "gpu.buffer.readback"
    const val COMMAND_BATCH: String = "gpu.command.batch"
    const val TELEMETRY_GET: String = "gpu.telemetry.get"
    const val EVT_FRAME_PRESENTED: String = "gpu.evt.framePresented"
    const val EVT_TELEMETRY: String = "gpu.evt.telemetry"
    const val EVT_CONTEXT_LOST: String = "gpu.evt.contextLost"
    const val PING: String = "gpu.ping"
    const val PONG: String = "gpu.pong"
    const val SHUTDOWN: String = "gpu.shutdown"
    const val RES_OK: String = "gpu.res.ok"
    const val RES_ERROR: String = "gpu.res.error"
}
