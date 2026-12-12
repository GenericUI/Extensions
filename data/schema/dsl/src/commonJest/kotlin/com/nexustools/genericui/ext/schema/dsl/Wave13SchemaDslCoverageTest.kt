package com.nexustools.genericui.ext.schema.dsl

import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.ext.schema.SchemaLayoutMode
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.BooleanFieldSpec
import com.nexustools.knode.schema.IntFieldSpec
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.SchemaBinaryCodec
import com.nexustools.knode.schema.SchemaDescriptor
import com.nexustools.knode.schema.SchemaJsonCodec
import com.nexustools.knode.schema.SchemaPreset
import com.nexustools.knode.schema.SchemaRegistry
import com.nexustools.knode.schema.StringFieldSpec

private data class W13DslModel(
    val title: String = "w13-dsl-default",
    val level: Int = 2,
    val enabled: Boolean = true
)

private data class W13DslMissingModel(val x: String = "missing")

private object W13DslDescriptor : SchemaDescriptor<W13DslModel> {
    override val schema: ObjectSchema = ObjectSchema(
        id = "w13_dsl_model",
        title = "W13 DSL Model",
        presets = listOf(
            SchemaPreset("hi", "High", values = mapOf("title" to "w13-hi", "level" to 10, "enabled" to false))
        ),
        nodes = listOf(
            StringFieldSpec("title", "Title", defaultValue = "w13-dsl-default", required = true),
            IntFieldSpec("level", "Level", defaultValue = 2, min = 1, max = 50),
            BooleanFieldSpec("enabled", "Enabled", defaultValue = true)
        )
    )

    override fun defaultInstance(): W13DslModel = W13DslModel()

    override fun toValueMap(instance: W13DslModel): Map<String, Any?> = linkedMapOf(
        "title" to instance.title,
        "level" to instance.level,
        "enabled" to instance.enabled
    )

    override fun fromValueMap(values: Map<String, Any?>): W13DslModel = W13DslModel(
        title = values["title"]?.toString() ?: "w13-dsl-default",
        level = (values["level"] as? Number)?.toInt() ?: 2,
        enabled = (values["enabled"] as? Boolean) ?: true
    )

    override fun toBinaryValue(instance: W13DslModel): BinaryValue =
        SchemaBinaryCodec.toBinaryValue(schema, toValueMap(instance))

    override fun fromBinaryValue(value: BinaryValue): W13DslModel =
        fromValueMap(SchemaBinaryCodec.fromBinaryValue(schema, value))

    override fun toJson(instance: W13DslModel): String =
        SchemaJsonCodec.encodeValues(schema, toValueMap(instance))

    override fun fromJson(json: String): W13DslModel =
        fromValueMap(SchemaJsonCodec.decodeValues(schema, json))
}

@JestSuite
val wave13SchemaDslCoverageSuite: JestSuiteNode = jestSuite("Wave13SchemaDslCoverage") {

    it("exercises schemaForm, buildSchemaForm, schemaModal reified and descriptor overloads including unregistered error paths", timeoutMs = 10_000L) {
        val host = VStack()
        SchemaRegistry.register(W13DslDescriptor)
        try {
            val f1 = host.schemaForm<W13DslModel>()
            expect(f1.getData()["title"] as String).toEqual("w13-dsl-default")

            val f2 = host.schemaForm<W13DslModel>(
                initialInstance = W13DslModel("custom", 8, false),
                layoutMode = SchemaLayoutMode.COMPACT_INLINE,
                labelTranslator = { "T:$it" },
                showHeader = true
            ) {
                addClass("w13-dsl-form")
            }
            expect(f2.hasClass("w13-dsl-form")).toBe(true)
            expect((f2.getData()["level"] as Number).toInt()).toBe(8)

            val built = buildSchemaForm(
                schema = W13DslDescriptor.schema,
                layoutMode = SchemaLayoutMode.STACKED,
                initialData = mapOf("title" to "built-13"),
                showHeader = true
            )
            expect(built.getData()["title"] as String).toEqual("built-13")

            val m1 = schemaModal<W13DslModel>()
            expect(m1.title).toEqual("W13 DSL Model")
            expect(m1.schema.id).toEqual("w13_dsl_model")

            var applied: W13DslModel? = null
            var cancelled = false
            val m2 = schemaModal<W13DslModel>(
                initialInstance = W13DslModel("m2", 14, true),
                layoutMode = SchemaLayoutMode.RESPONSIVE_GRID,
                labelTranslator = { "M:$it" },
                modalTitle = "Explicit W13 Title",
                applyButtonText = "Apply13",
                cancelButtonText = "Cancel13",
                resetDefaultsButtonText = "Reset13",
                headerSlot = Label("H13"),
                previewSlot = Label("P13"),
                validateOnApply = true,
                closeOnApply = true,
                onApply = { applied = it },
                onCancel = { cancelled = true }
            ) {
                addClass("w13-dsl-modal")
            }
            expect(m2.hasClass("w13-dsl-modal")).toBe(true)
            expect(m2.title).toEqual("Explicit W13 Title")
            m2.applyButton.triggerClick()
            expect(applied).toEqual(W13DslModel("m2", 14, true))
            m2.cancelButton.triggerClick()
            expect(cancelled).toBe(true)

            var threwForm = false
            try { host.schemaForm<W13DslMissingModel>() } catch (_: IllegalStateException) { threwForm = true }
            expect(threwForm).toBe(true)

            var threwModal = false
            try { schemaModal<W13DslMissingModel>() } catch (_: IllegalStateException) { threwModal = true }
            expect(threwModal).toBe(true)
        } finally {
            SchemaRegistry.unregister(W13DslDescriptor.schema.id)
        }
    }
}
