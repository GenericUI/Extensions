package com.nexustools.genericui.ext.remote.protocol

/**
 * Discriminator opcodes for framed binary GenericUI remote messages.
 */
enum class RemoteMessageType(val code: Byte) {
    HELLO(1),
    HELLO_ACK(2),
    CAPABILITIES(3),
    CREATE_COMPONENT(4),
    TREE_MUTATION(5),
    UPDATE_PROPS(6),
    UPDATE_STYLE(7),
    EVENT(8),
    WINDOW_CHROME(9),
    EXTENSION_COMMAND(10),
    GOODBYE(11);

    companion object {
        fun fromCode(code: Byte): RemoteMessageType =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("Unknown RemoteMessageType code: $code")
    }
}
