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

private data class W14DslModel(
    val name: String = "w14-default",
    val count: Int = 4,
    val active: Boolean = false
)

private data class W14DslUnregisteredModel(val value: String = "none")

private object W14DslDescriptor : SchemaDescriptor<W14DslModel> {
    override val schema: ObjectSchema = ObjectSchema(
        id = "w14_dsl_model",
        title = "W14 DSL",
        presets = listOf(
            SchemaPreset("presetA", "Preset A", values = mapOf("name" to "preset-a", "count" to 15, "active" to true))
        ),
        nodes = listOf(
            StringFieldSpec("name", "Name", defaultValue = "w14-default", required = true),
            IntFieldSpec("count", "Count", defaultValue = 4, min = 1, max = 100),
            BooleanFieldSpec("active", "Active", defaultValue = false)
        )
    )

    override fun defaultInstance(): W14DslModel = W14DslModel()

    override fun toValueMap(instance: W14DslModel): Map<String, Any?> = linkedMapOf(
        "name" to instance.name,
        "count" to instance.count,
        "active" to instance.active
    )

    override fun fromValueMap(values: Map<String, Any?>): W14DslModel = W14DslModel(
        name = values["name"]?.toString() ?: "w14-default",
        count = (values["count"] as? Number)?.toInt() ?: 4,
        active = (values["active"] as? Boolean) ?: false
    )

    override fun toBinaryValue(instance: W14DslModel): BinaryValue =
        SchemaBinaryCodec.toBinaryValue(schema, toValueMap(instance))

    override fun fromBinaryValue(value: BinaryValue): W14DslModel =
        fromValueMap(SchemaBinaryCodec.fromBinaryValue(schema, value))

    override fun toJson(instance: W14DslModel): String =
        SchemaJsonCodec.encodeValues(schema, toValueMap(instance))

    override fun fromJson(json: String): W14DslModel =
        fromValueMap(SchemaJsonCodec.decodeValues(schema, json))
}

@JestSuite
val wave14SchemaDslCoverageSuite: JestSuiteNode = jestSuite("Wave14SchemaDslCoverage") {

    it("covers all reified and descriptor schemaForm/schemaModal DSL overloads and defaults", timeoutMs = 10_000L) {
        val container = VStack()
        SchemaRegistry.register(W14DslDescriptor)
        try {
            // Reified schemaForm with default init and parameters
            val defaultForm = container.schemaForm<W14DslModel>()
            expect(defaultForm.getData()["name"] as String).toEqual("w14-default")
            expect(container.children.contains(defaultForm)).toBe(true)

            // Reified schemaForm with explicit parameters and init block
            val customForm = container.schemaForm<W14DslModel>(
                initialInstance = W14DslModel("custom-14", 22, true),
                layoutMode = SchemaLayoutMode.COMPACT_INLINE,
                labelTranslator = { "DSL:$it" },
                customRenderers = emptyMap(),
                showHeader = true
            ) {
                addClass("w14-custom-dsl-form")
            }
            expect(customForm.hasClass("w14-custom-dsl-form")).toBe(true)
            expect((customForm.getData()["count"] as Number).toInt()).toBe(22)
            expect(customForm.getData()["active"]).toBe(true)

            // Descriptor schemaForm with default init
            val descForm = container.schemaForm(W14DslDescriptor)
            expect(descForm.getData()["name"] as String).toEqual("w14-default")

            // Reified schemaModal with default init and parameters
            val defaultModal = schemaModal<W14DslModel>()
            expect(defaultModal.title).toEqual("W14 DSL")
            expect(defaultModal.schema.id).toEqual("w14_dsl_model")

            // Reified schemaModal with explicit parameters and init block
            var applied: W14DslModel? = null
            var cancelled = false
            val fullModal = schemaModal<W14DslModel>(
                initialInstance = W14DslModel("modal-14", 31, true),
                layoutMode = SchemaLayoutMode.RESPONSIVE_GRID,
                labelTranslator = { "MD:$it" },
                customRenderers = emptyMap(),
                modalTitle = "Custom W14 Modal",
                applyButtonText = "Accept",
                cancelButtonText = "Dismiss",
                resetDefaultsButtonText = "Defaults",
                headerSlot = Label("W14 Header"),
                previewSlot = Label("W14 Preview"),
                validateOnApply = false,
                closeOnApply = false,
                onApply = { applied = it },
                onCancel = { cancelled = true }
            ) {
                addClass("w14-custom-dsl-modal")
            }
            expect(fullModal.hasClass("w14-custom-dsl-modal")).toBe(true)
            expect(fullModal.title).toEqual("Custom W14 Modal")
            fullModal.applyButton.triggerClick()
            expect(applied).toEqual(W14DslModel("modal-14", 31, true))
            fullModal.cancelButton.triggerClick()
            expect(cancelled).toBe(true)

            // Descriptor schemaModal with default init
            val descModal = schemaModal(W14DslDescriptor)
            expect(descModal.schema.id).toEqual("w14_dsl_model")

            // Unregistered reified errors
            var threwForm = false
            try { container.schemaForm<W14DslUnregisteredModel>() } catch (_: IllegalStateException) { threwForm = true }
            expect(threwForm).toBe(true)

            var threwModal = false
            try { schemaModal<W14DslUnregisteredModel>() } catch (_: IllegalStateException) { threwModal = true }
            expect(threwModal).toBe(true)
        } finally {
            SchemaRegistry.unregister(W14DslDescriptor.schema.id)
        }
    }
}
