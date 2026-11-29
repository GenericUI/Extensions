package com.nexustools.genericui.ext.svg.remote

/**
 * Framed binary vector/scene synchronization opcodes for `:extensions:graphics:svg:remote`.
 */
enum class SvgRemoteCommandOp(val code: Byte) {
    SYNC_XML_SCENE(1),
    INVALIDATE(2);

    companion object {
        fun fromCode(code: Byte): SvgRemoteCommandOp =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("Unknown SvgRemoteCommandOp: $code")
    }
}
