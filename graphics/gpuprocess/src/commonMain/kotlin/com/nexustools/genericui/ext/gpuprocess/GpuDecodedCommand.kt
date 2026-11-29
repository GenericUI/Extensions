package com.nexustools.genericui.ext.gpuprocess

/**
 * Single decoded binary GPU command emitted by [GpuCommandEncoder.decodeBatch].
 */
data class GpuDecodedCommand(
    val op: GpuCommandOp,
    val flags: Int = 0,
    val resourceId: Long = 0L,
    val secondaryId: Long = 0L,
    val arg0: Int = 0,
    val arg1: Int = 0,
    val arg2: Int = 0,
    val arg3: Int = 0,
    val label: String = "",
    val payload: ByteArray = ByteArray(0)
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GpuDecodedCommand) return false
        return op == other.op &&
            flags == other.flags &&
            resourceId == other.resourceId &&
            secondaryId == other.secondaryId &&
            arg0 == other.arg0 &&
            arg1 == other.arg1 &&
            arg2 == other.arg2 &&
            arg3 == other.arg3 &&
            label == other.label &&
            payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = op.hashCode()
        result = 31 * result + flags
        result = 31 * result + resourceId.hashCode()
        result = 31 * result + secondaryId.hashCode()
        result = 31 * result + arg0
        result = 31 * result + arg1
        result = 31 * result + arg2
        result = 31 * result + arg3
        result = 31 * result + label.hashCode()
        result = 31 * result + payload.contentHashCode()
        return result
    }
}
