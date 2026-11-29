package com.nexustools.genericui.ext.remote.protocol

/**
 * Structural component tree mutation opcodes.
 */
enum class RemoteTreeMutationKind(val code: Byte) {
    ATTACH_ROOT(1),
    ADD_CHILD(2),
    REMOVE_CHILD(3),
    CLEAR_CHILDREN(4),
    DISPOSE(5),
    ADD_TAB(6),
    REMOVE_TAB(7),
    SET_CENTRAL_DOCUMENT(8),
    ATTACH_DOCK_AREA(9),
    SET_CUSTOM_TAB_HEADER(10);

    companion object {
        fun fromCode(code: Byte): RemoteTreeMutationKind =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("Unknown RemoteTreeMutationKind code: $code")
    }
}
