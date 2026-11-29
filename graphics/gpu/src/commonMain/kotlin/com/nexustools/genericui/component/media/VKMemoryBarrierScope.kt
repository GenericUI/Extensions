package com.nexustools.genericui.component.media

/**
 * Memory synchronization barrier scope between compute, transfer, indirect draw/dispatch, and host access.
 */
enum class VKMemoryBarrierScope {
    SHADER_WRITE_TO_SHADER_READ,
    SHADER_WRITE_TO_INDIRECT_READ,
    SHADER_WRITE_TO_HOST_READ,
    HOST_WRITE_TO_SHADER_READ,
    TRANSFER_WRITE_TO_SHADER_READ
}
