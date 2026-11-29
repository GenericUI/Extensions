package com.nexustools.genericui.ext.remote.protocol

/**
 * Value discriminator for strongly-typed remote component properties.
 */
enum class RemotePropValueKind(val code: Byte) {
    NULL(0),
    STRING(1),
    INT(2),
    LONG(3),
    FLOAT(4),
    DOUBLE(5),
    BOOLEAN(6),
    BYTES(7),
    STRING_LIST(8),
    STRING_PAIR_LIST(9),
    STRING_TRIPLE_LIST(10),
    FLOAT_ARRAY(11),
    STRING_MATRIX(12);

    companion object {
        fun fromCode(code: Byte): RemotePropValueKind =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("Unknown RemotePropValueKind code: $code")
    }
}
