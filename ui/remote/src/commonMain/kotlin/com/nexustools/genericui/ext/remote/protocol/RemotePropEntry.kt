package com.nexustools.genericui.ext.remote.protocol

/**
 * Typed key/value property entry exchanged during component creation or updates.
 */
data class RemotePropEntry(
    val key: String,
    val kind: RemotePropValueKind,
    val stringValue: String? = null,
    val intValue: Int = 0,
    val longValue: Long = 0L,
    val floatValue: Float = 0f,
    val doubleValue: Double = 0.0,
    val boolValue: Boolean = false,
    val bytesValue: ByteArray? = null,
    val stringListValue: List<String>? = null,
    val stringPairListValue: List<Pair<String, String>>? = null,
    val stringTripleListValue: List<Triple<String, String, String?>>? = null,
    val floatArrayValue: FloatArray? = null,
    val stringMatrixValue: List<List<String>>? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemotePropEntry) return false
        return key == other.key &&
            kind == other.kind &&
            stringValue == other.stringValue &&
            intValue == other.intValue &&
            longValue == other.longValue &&
            floatValue == other.floatValue &&
            doubleValue == other.doubleValue &&
            boolValue == other.boolValue &&
            (bytesValue contentEquals other.bytesValue) &&
            stringListValue == other.stringListValue &&
            stringPairListValue == other.stringPairListValue &&
            stringTripleListValue == other.stringTripleListValue &&
            (floatArrayValue contentEquals other.floatArrayValue) &&
            stringMatrixValue == other.stringMatrixValue
    }

    override fun hashCode(): Int {
        var result = key.hashCode()
        result = 31 * result + kind.hashCode()
        result = 31 * result + (stringValue?.hashCode() ?: 0)
        result = 31 * result + intValue
        result = 31 * result + longValue.hashCode()
        result = 31 * result + floatValue.hashCode()
        result = 31 * result + doubleValue.hashCode()
        result = 31 * result + boolValue.hashCode()
        result = 31 * result + (bytesValue?.contentHashCode() ?: 0)
        result = 31 * result + (stringListValue?.hashCode() ?: 0)
        result = 31 * result + (stringPairListValue?.hashCode() ?: 0)
        result = 31 * result + (stringTripleListValue?.hashCode() ?: 0)
        result = 31 * result + (floatArrayValue?.contentHashCode() ?: 0)
        result = 31 * result + (stringMatrixValue?.hashCode() ?: 0)
        return result
    }

    companion object {
        fun ofNull(key: String): RemotePropEntry = RemotePropEntry(key, RemotePropValueKind.NULL)
        fun ofString(key: String, value: String?): RemotePropEntry =
            if (value == null) ofNull(key) else RemotePropEntry(key, RemotePropValueKind.STRING, stringValue = value)
        fun ofInt(key: String, value: Int): RemotePropEntry =
            RemotePropEntry(key, RemotePropValueKind.INT, intValue = value)
        fun ofLong(key: String, value: Long): RemotePropEntry =
            RemotePropEntry(key, RemotePropValueKind.LONG, longValue = value)
        fun ofFloat(key: String, value: Float): RemotePropEntry =
            RemotePropEntry(key, RemotePropValueKind.FLOAT, floatValue = value)
        fun ofDouble(key: String, value: Double): RemotePropEntry =
            RemotePropEntry(key, RemotePropValueKind.DOUBLE, doubleValue = value)
        fun ofBoolean(key: String, value: Boolean): RemotePropEntry =
            RemotePropEntry(key, RemotePropValueKind.BOOLEAN, boolValue = value)
        fun ofBytes(key: String, value: ByteArray?): RemotePropEntry =
            if (value == null) ofNull(key) else RemotePropEntry(key, RemotePropValueKind.BYTES, bytesValue = value)
        fun ofStringList(key: String, value: List<String>): RemotePropEntry =
            RemotePropEntry(key, RemotePropValueKind.STRING_LIST, stringListValue = value)
        fun ofStringPairs(key: String, value: List<Pair<String, String>>): RemotePropEntry =
            RemotePropEntry(key, RemotePropValueKind.STRING_PAIR_LIST, stringPairListValue = value)
        fun ofStringTriples(key: String, value: List<Triple<String, String, String?>>): RemotePropEntry =
            RemotePropEntry(key, RemotePropValueKind.STRING_TRIPLE_LIST, stringTripleListValue = value)
        fun ofFloatArray(key: String, value: FloatArray): RemotePropEntry =
            RemotePropEntry(key, RemotePropValueKind.FLOAT_ARRAY, floatArrayValue = value)
        fun ofStringMatrix(key: String, value: List<List<String>>): RemotePropEntry =
            RemotePropEntry(key, RemotePropValueKind.STRING_MATRIX, stringMatrixValue = value)
    }
}
