package com.nexustools.genericui.ext.schema

import com.nexustools.genericui.component.system.PreferenceStore
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.SchemaBinaryCodec
import com.nexustools.knode.schema.SchemaDescriptor
import com.nexustools.knode.schema.SchemaFieldSpec
import com.nexustools.knode.schema.SchemaSeparatorSpec
import com.nexustools.knode.schema.SchemaValueCodec

/**
 * Bridges KNode [ObjectSchema] / [SchemaDescriptor] value maps with [PreferenceStore] persistence.
 */
object SchemaPreferenceCodec {

    fun toBinaryValue(schema: ObjectSchema, values: Map<String, Any?>): BinaryValue {
        SchemaExtension.install()
        return SchemaBinaryCodec.toBinaryValue(schema, values)
    }

    fun fromBinaryValue(schema: ObjectSchema, value: BinaryValue?): LinkedHashMap<String, Any?> {
        SchemaExtension.install()
        return SchemaBinaryCodec.fromBinaryValue(schema, value)
    }

    fun saveTo(
        store: PreferenceStore,
        keyOrPrefix: String,
        schema: ObjectSchema,
        values: Map<String, Any?>,
        perFieldKeys: Boolean = false
    ) {
        SchemaExtension.install()
        val coerced = SchemaValueCodec.coerceObjectValues(schema, values)
        if (perFieldKeys) {
            for ((k, v) in coerced) {
                val normalized = SchemaValueCodec.tryExternalColorToHex(v) ?: v
                store.putValue("$keyOrPrefix.$k", BinaryObjectCodec.toValue(normalized))
            }
        } else {
            store.putValue(keyOrPrefix, SchemaBinaryCodec.toBinaryValue(schema, coerced))
        }
        store.flush()
    }

    fun loadFrom(
        store: PreferenceStore,
        keyOrPrefix: String,
        schema: ObjectSchema
    ): LinkedHashMap<String, Any?> {
        SchemaExtension.install()
        val singleValue = store.getValue(keyOrPrefix)
        if (singleValue != null && (singleValue.isObject || singleValue.isMap)) {
            return SchemaBinaryCodec.fromBinaryValue(schema, singleValue)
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

fun <T : Any> SchemaDescriptor<T>.saveTo(
    store: PreferenceStore,
    keyOrPrefix: String,
    instance: T,
    perFieldKeys: Boolean = false
) {
    SchemaPreferenceCodec.saveTo(store, keyOrPrefix, schema, toValueMap(instance), perFieldKeys)
}

fun <T : Any> SchemaDescriptor<T>.loadFrom(
    store: PreferenceStore,
    keyOrPrefix: String
): T = fromValueMap(SchemaPreferenceCodec.loadFrom(store, keyOrPrefix, schema))
