package com.nexustools.genericui.ext.schema

import com.nexustools.genericui.component.system.PreferenceStore
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue

/**
 * Bridges [ObjectSchema] value maps directly with `knode`'s [BinaryValue] AST and
 * [PreferenceStore] persistence.
 */
object SchemaPreferenceCodec {

    fun toBinaryValue(schema: ObjectSchema, values: Map<String, Any?>): BinaryValue {
        val coerced = SchemaValueCodec.coerceObjectValues(schema, values)
        val entries = LinkedHashMap<String, BinaryValue>(coerced.size)
        for ((k, v) in coerced) {
            entries[k] = BinaryObjectCodec.toValue(v)
        }
        return BinaryValue.ofObject(entries)
    }

    fun fromBinaryValue(schema: ObjectSchema, value: BinaryValue?): LinkedHashMap<String, Any?> {
        if (value == null || value.isNull) {
            return schema.resolveDefaults()
        }
        val rawMap = LinkedHashMap<String, Any?>(value.mapEntries.size)
        for ((k, v) in value.mapEntries) {
            rawMap[k] = v.toPlainValue()
        }
        return SchemaValueCodec.coerceObjectValues(schema, rawMap)
    }

    fun saveTo(
        store: PreferenceStore,
        keyOrPrefix: String,
        schema: ObjectSchema,
        values: Map<String, Any?>,
        perFieldKeys: Boolean = false
    ) {
        val coerced = SchemaValueCodec.coerceObjectValues(schema, values)
        if (perFieldKeys) {
            for ((k, v) in coerced) {
                store.putValue("$keyOrPrefix.$k", BinaryObjectCodec.toValue(v))
            }
        } else {
            store.putValue(keyOrPrefix, toBinaryValue(schema, coerced))
        }
        store.flush()
    }

    fun loadFrom(
        store: PreferenceStore,
        keyOrPrefix: String,
        schema: ObjectSchema
    ): LinkedHashMap<String, Any?> {
        val singleValue = store.getValue(keyOrPrefix)
        if (singleValue != null && (singleValue.isObject || singleValue.isMap)) {
            return fromBinaryValue(schema, singleValue)
        }
        val prefix = "$keyOrPrefix."
        val gathered = LinkedHashMap<String, Any?>()
        var foundPrefixed = false
        for (node in schema.nodes) {
            if (node is SchemaSeparatorSpec) continue
            val direct = store.getValue("$prefix${node.key}")
            if (direct != null) {
                gathered[node.key] = direct.toPlainValue()
                foundPrefixed = true
            } else if (node is SchemaFieldSpec) {
                for (legacy in node.legacyKeys) {
                    val legacyElem = store.getValue("$prefix$legacy") ?: store.getValue(legacy)
                    if (legacyElem != null) {
                        gathered[node.key] = legacyElem.toPlainValue()
                        foundPrefixed = true
                        break
                    }
                }
            }
        }
        return if (foundPrefixed) {
            SchemaValueCodec.coerceObjectValues(schema, gathered)
        } else {
            schema.resolveDefaults()
        }
    }
}
