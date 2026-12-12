package com.nexustools.genericui.ext.schema.dsl

import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.ext.schema.SchemaLayoutMode
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.IntFieldSpec
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.SchemaBinaryCodec
import com.nexustools.knode.schema.SchemaDescriptor
import com.nexustools.knode.schema.SchemaJsonCodec
import com.nexustools.knode.schema.SchemaPreset
import com.nexustools.knode.schema.SchemaRegistry
import com.nexustools.knode.schema.StringFieldSpec
import com.nexustools.knode.schema.dsl.objectSchema

private data class Wave7DslConfig(
    val name: String = "default-name",
    val count: Int = 7
)

private object Wave7DslDescriptor : SchemaDescriptor<Wave7DslConfig> {
    override val schema: ObjectSchema = ObjectSchema(
        id = "wave7_dsl_cfg",
        title = "Wave7 DSL Config",
        presets = listOf(SchemaPreset("p1", "Preset 1", values = mapOf("name" to "preset-name", "count" to 99))),
        nodes = listOf(
            StringFieldSpec("name", "Name", defaultValue = "default-name", required = true),
            IntFieldSpec("count", "Count", defaultValue = 7, min = 1, max = 100)
        )
    )

    override fun defaultInstance(): Wave7DslConfig = Wave7DslConfig()
    override fun toValueMap(instance: Wave7DslConfig): Map<String, Any?> = linkedMapOf(
        "name" to instance.name,
        "count" to instance.count
    )
    override fun fromValueMap(values: Map<String, Any?>): Wave7DslConfig = Wave7DslConfig(
        name = values["name"]?.toString() ?: "default-name",
        count = (values["count"] as? Number)?.toInt() ?: 7
    )
    override fun toBinaryValue(instance: Wave7DslConfig): BinaryValue =
        SchemaBinaryCodec.toBinaryValue(schema, toValueMap(instance))
    override fun fromBinaryValue(value: BinaryValue): Wave7DslConfig =
        fromValueMap(SchemaBinaryCodec.fromBinaryValue(schema, value))
    override fun toJson(instance: Wave7DslConfig): String =
        SchemaJsonCodec.encodeValues(schema, toValueMap(instance))
    override fun fromJson(json: String): Wave7DslConfig =
        fromValueMap(SchemaJsonCodec.decodeValues(schema, json))
}

@JestSuite
val wave7SchemaDslSuite: JestSuiteNode = jestSuite("Wave7SchemaDslTest") {

    it("covers all SchemaUiDsl schemaForm, buildSchemaForm, and schemaModal overloads and default-arg variants") {
        SchemaRegistry.register(Wave7DslDescriptor)
        try {
            val rawSchema = objectSchema(id = "wave7_raw", title = "Wave7 Raw") {
                stringField("label", "Label", defaultValue = "init")
                intField("size", "Size", defaultValue = 12)
            }

            val host = VStack()

            // 1. AbstractContainer.schemaForm(schema, ...)
            var rawInitRan = false
            val fRawDefault = host.schemaForm(rawSchema)
            val fRawCustom = host.schemaForm(
                schema = rawSchema,
                layoutMode = SchemaLayoutMode.RESPONSIVE_GRID,
                initialData = mapOf("label" to "overridden", "size" to 24),
                labelTranslator = { "T:$it" },
                showHeader = true
            ) {
                rawInitRan = true
            }
            expect(rawInitRan).toBe(true)
            expect(fRawDefault.getData()["label"]).toEqual("init")
            expect(fRawCustom.getData()["label"]).toEqual("overridden")

            // 2. AbstractContainer.schemaForm(id, ...) with default title/description/version
            val fIdDefaults = host.schemaForm(id = "wave7_id_def") {
                stringField("k", "K", defaultValue = "v")
            }
            expect(fIdDefaults.getData()["k"]).toEqual("v")

            // 3. AbstractContainer.schemaForm(descriptor, ...)
            var descInitRan = false
            val fDescDefault = host.schemaForm(Wave7DslDescriptor)
            val fDescCustom = host.schemaForm(
                descriptor = Wave7DslDescriptor,
                initialInstance = Wave7DslConfig("custom-desc", 42),
                layoutMode = SchemaLayoutMode.TABBED,
                showHeader = true
            ) {
                descInitRan = true
            }
            expect(descInitRan).toBe(true)
            expect(fDescDefault.getData()["count"]).toEqual(7)
            expect(fDescCustom.getData()["name"]).toEqual("custom-desc")

            // 4. Inline reified AbstractContainer.schemaForm<T>(...)
            var reifiedInitRan = false
            val fReifiedDefault = host.schemaForm<Wave7DslConfig>()
            val fReifiedCustom = host.schemaForm<Wave7DslConfig>(
                initialInstance = Wave7DslConfig("reified", 55),
                layoutMode = SchemaLayoutMode.COMPACT_INLINE,
                showHeader = true
            ) {
                reifiedInitRan = true
            }
            expect(reifiedInitRan).toBe(true)
            expect(fReifiedDefault.getData()["name"]).toEqual("default-name")
            expect(fReifiedCustom.getData()["count"]).toEqual(55)
            expect(host.children.size).toEqual(7)

            // 5. buildSchemaForm(schema, ...)
            var builtInitRan = false
            val builtDefault = buildSchemaForm(rawSchema)
            val builtCustom = buildSchemaForm(
                schema = rawSchema,
                layoutMode = SchemaLayoutMode.STACKED,
                initialData = mapOf("size" to 30),
                showHeader = true
            ) {
                builtInitRan = true
            }
            expect(builtInitRan).toBe(true)
            expect(builtDefault.getData()["size"]).toEqual(12)
            expect(builtCustom.getData()["size"]).toEqual(30)

            // 6. schemaModal(schema, ...)
            var schemaModalApplied: Map<String, Any?>? = null
            var schemaModalCancelled = false
            var schemaModalInitRan = false
            val mRawDefault = schemaModal(schema = rawSchema)
            val mRawCustom = schemaModal(
                schema = rawSchema,
                initialData = mapOf("label" to "modal-val"),
                layoutMode = SchemaLayoutMode.STACKED,
                modalTitle = "Custom Raw Modal",
                applyButtonText = "Save",
                cancelButtonText = "Back",
                resetDefaultsButtonText = "Reset",
                showPresetSelector = false,
                showResetDefaultsButton = false,
                headerSlot = Label("H"),
                previewSlot = Label("P"),
                validateOnApply = true,
                closeOnApply = false,
                onApply = { _, data -> schemaModalApplied = data },
                onCancel = { schemaModalCancelled = true }
            ) {
                schemaModalInitRan = true
            }
            expect(schemaModalInitRan).toBe(true)
            expect(mRawDefault.title).toEqual("Wave7 Raw")
            mRawCustom.applyButton.triggerClick()
            expect(schemaModalApplied?.get("label")).toEqual("modal-val")
            mRawCustom.cancelButton.triggerClick()
            expect(schemaModalCancelled).toBe(true)

            // 7. schemaModal(id, ...) with default title/description/version
            val mIdDefault = schemaModal(id = "wave7_m_id") {
                stringField("m", "M", defaultValue = "ok")
            }
            expect(mIdDefault.form.getData()["m"]).toEqual("ok")

            // 8. schemaModal(descriptor, ...)
            var descApplied: Wave7DslConfig? = null
            var descCancelled = false
            var descModalInitRan = false
            val mDescDefault = schemaModal(descriptor = Wave7DslDescriptor)
            val mDescCustom = schemaModal(
                descriptor = Wave7DslDescriptor,
                initialInstance = Wave7DslConfig("desc-modal", 15),
                layoutMode = SchemaLayoutMode.STACKED,
                modalTitle = "Descriptor Modal",
                onApply = { descApplied = it },
                onCancel = { descCancelled = true }
            ) {
                descModalInitRan = true
            }
            expect(descModalInitRan).toBe(true)
            expect(mDescDefault.title).toEqual("Wave7 DSL Config")
            mDescCustom.applyButton.triggerClick()
            expect(descApplied).toEqual(Wave7DslConfig("desc-modal", 15))
            mDescCustom.cancelButton.triggerClick()
            expect(descCancelled).toBe(true)

            // 9. Inline reified schemaModal<T>(...)
            var reifiedApplied: Wave7DslConfig? = null
            var reifiedCancelled = false
            var reifiedModalInitRan = false
            val mReifiedDefault = schemaModal<Wave7DslConfig>()
            val mReifiedCustom = schemaModal<Wave7DslConfig>(
                initialInstance = Wave7DslConfig("reified-modal", 88),
                layoutMode = SchemaLayoutMode.STACKED,
                modalTitle = "Reified Modal",
                onApply = { reifiedApplied = it },
                onCancel = { reifiedCancelled = true }
            ) {
                reifiedModalInitRan = true
            }
            expect(reifiedModalInitRan).toBe(true)
            expect(mReifiedDefault.form.getData()["name"]).toEqual("default-name")
            mReifiedCustom.applyButton.triggerClick()
            expect(reifiedApplied).toEqual(Wave7DslConfig("reified-modal", 88))
            mReifiedCustom.cancelButton.triggerClick()
            expect(reifiedCancelled).toBe(true)
        } finally {
            SchemaRegistry.unregister(Wave7DslDescriptor.schema.id)
        }
    }
}
