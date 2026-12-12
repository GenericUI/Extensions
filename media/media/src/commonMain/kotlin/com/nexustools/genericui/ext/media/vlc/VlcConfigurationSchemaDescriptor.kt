package com.nexustools.genericui.ext.media.vlc

import com.nexustools.genericui.ext.media.MediaPlayerSettingsSchemaFactory
import com.nexustools.genericui.ext.media.MediaPlayerSettingsTarget
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.SchemaBinaryCodec
import com.nexustools.knode.schema.SchemaDescriptor
import com.nexustools.knode.schema.SchemaJsonCodec

/**
 * [SchemaDescriptor] binding [VlcConfiguration] to `knode:extensions:schema` & `:extensions:data:schema` persistence and forms.
 */
object VlcConfigurationSchemaDescriptor : SchemaDescriptor<VlcConfiguration> {
    override val schema: ObjectSchema
        get() = MediaPlayerSettingsSchemaFactory.buildVlcSettingsSchema(MediaPlayerSettingsTarget.BOTH)

    override fun defaultInstance(): VlcConfiguration = VlcConfiguration()

    override fun toValueMap(instance: VlcConfiguration): Map<String, Any?> =
        MediaPlayerSettingsSchemaFactory.toValueMap(instance)

    override fun fromValueMap(values: Map<String, Any?>): VlcConfiguration =
        MediaPlayerSettingsSchemaFactory.fromValueMap(values)

    override fun toBinaryValue(instance: VlcConfiguration): BinaryValue =
        SchemaBinaryCodec.toBinaryValue(schema, toValueMap(instance))

    override fun fromBinaryValue(value: BinaryValue): VlcConfiguration =
        fromValueMap(SchemaBinaryCodec.fromBinaryValue(schema, value))

    override fun toJson(instance: VlcConfiguration): String =
        SchemaJsonCodec.encodeValues(schema, toValueMap(instance))

    override fun fromJson(json: String): VlcConfiguration =
        fromValueMap(SchemaJsonCodec.decodeValues(schema, json))
}
