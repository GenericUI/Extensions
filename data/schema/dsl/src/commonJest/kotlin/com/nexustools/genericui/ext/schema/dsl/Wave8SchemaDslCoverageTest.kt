package com.nexustools.genericui.ext.schema.dsl

import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.ext.schema.SchemaCustomFieldRenderer
import com.nexustools.genericui.ext.schema.SchemaFieldController
import com.nexustools.genericui.ext.schema.SchemaForm
import com.nexustools.genericui.ext.schema.SchemaLayoutMode
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.CustomFieldSpec
import com.nexustools.knode.schema.IntFieldSpec
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.SchemaBinaryCodec
import com.nexustools.knode.schema.SchemaConstraintTarget
import com.nexustools.knode.schema.SchemaDescriptor
import com.nexustools.knode.schema.SchemaEvalContext
import com.nexustools.knode.schema.SchemaJsonCodec
import com.nexustools.knode.schema.SchemaPreset
import com.nexustools.knode.schema.SchemaRegistry
import com.nexustools.knode.schema.StringFieldSpec
import com.nexustools.knode.schema.dsl.objectSchema

private data class Wave8SchemaModel(
    val title: String = "default-title",
    val limit: Int = 5
)

private data class Wave8UnregisteredModel(val x: Int = 1)

private object Wave8SchemaDescriptor : SchemaDescriptor<Wave8SchemaModel> {
    override val schema: ObjectSchema = ObjectSchema(
        id = "wave8_schema_model",
        title = "Wave8 Model",
        presets = listOf(
            SchemaPreset("low", "Low", values = mapOf("title" to "low-title", "limit" to 2)),
            SchemaPreset("high", "High", values = mapOf("title" to "high-title", "limit" to 50))
        ),
        nodes = listOf(
            StringFieldSpec("title", "Title", defaultValue = "default-title", required = true),
            IntFieldSpec("limit", "Limit", defaultValue = 5, min = 1, max = 100)
        )
    )

    override fun defaultInstance(): Wave8SchemaModel = Wave8SchemaModel()
    override fun toValueMap(instance: Wave8SchemaModel): Map<String, Any?> = linkedMapOf(
        "title" to instance.title,
        "limit" to instance.limit
    )
    override fun fromValueMap(values: Map<String, Any?>): Wave8SchemaModel = Wave8SchemaModel(
        title = values["title"]?.toString() ?: "default-title",
        limit = (values["limit"] as? Number)?.toInt() ?: 5
    )
    override fun toBinaryValue(instance: Wave8SchemaModel): BinaryValue =
        SchemaBinaryCodec.toBinaryValue(schema, toValueMap(instance))
    override fun fromBinaryValue(value: BinaryValue): Wave8SchemaModel =
        fromValueMap(SchemaBinaryCodec.fromBinaryValue(schema, value))
    override fun toJson(instance: Wave8SchemaModel): String =
        SchemaJsonCodec.encodeValues(schema, toValueMap(instance))
    override fun fromJson(json: String): Wave8SchemaModel =
        fromValueMap(SchemaJsonCodec.decodeValues(schema, json))
}

private class Wave8CustomFieldController(
    override val spec: CustomFieldSpec,
    initialContext: SchemaEvalContext,
    labelText: String
) : SchemaFieldController() {
    override val key: String = spec.key
    override val labelComponent: Label = Label(labelText)
    override val labelHeaderContainer: HStack = HStack().also { it.addChild(labelComponent) }
    override val rootComponent: AbstractComponent = Label("custom:${spec.key}")
    override val errorLabel: Label? = null

    private val listeners = mutableListOf<(Any?) -> Unit>()
    private var currentVal: Any? = spec.defaultValue
    override var value: Any?
        get() = currentVal
        set(newValue) {
            currentVal = newValue
            listeners.toList().forEach { it(newValue) }
        }
    override var savedValue: Any? = spec.defaultValue

    override fun applyEnabledState(enabled: Boolean) {
        rootComponent.isEnabled = enabled
    }

    override fun setValueAndSaved(value: Any?) {
        currentVal = value
        savedValue = value
    }

    override fun save() {
        savedValue = currentVal
    }

    override fun reset() {
        value = savedValue
    }

    override fun resetToDefault() {
        value = spec.defaultValue
    }

    override fun validate(context: SchemaEvalContext): Boolean = true

    override fun applyConstraint(target: SchemaConstraintTarget, constraintValue: Any?) {}

    override fun onChange(listener: (Any?) -> Unit): Disposable {
        listeners.add(listener)
        return object : Disposable {
            override var isDisposed: Boolean = false
            override fun dispose() {
                isDisposed = true
                listeners.remove(listener)
            }
        }
    }
}

private class Wave8CustomFieldRenderer : SchemaCustomFieldRenderer {
    override val rendererId: String = "wave8-badge-renderer"
    var invocations: Int = 0

    override fun createFieldController(
        spec: CustomFieldSpec,
        initialContext: SchemaEvalContext,
        labelText: String,
        hostForm: SchemaForm
    ): SchemaFieldController {
        invocations++
        return Wave8CustomFieldController(spec, initialContext, labelText)
    }
}

@JestSuite
val wave8SchemaDslCoverageSuite: JestSuiteNode = jestSuite("Wave8SchemaDslCoverageTest") {

    it("covers schemaModal presetSelector default-true branch, customRenderers, inline-schema modal/form options, and reified errors") {
        val renderer = Wave8CustomFieldRenderer()
        val renderers = mapOf(renderer.rendererId to renderer)

        val schemaWithPresets = objectSchema(
            id = "wave8_presets_schema",
            title = "Presets Schema",
            description = "Has presets for default showPresetSelector=true",
            version = 3
        ) {
            preset("fast", "Fast", values = mapOf("mode" to "turbo"))
            stringField("mode", "Mode", defaultValue = "balanced")
            customField("badge", "Badge", rendererId = "wave8-badge-renderer", defaultValue = "alpha")
        }

        // Hits default showPresetSelector = schema.presets.isNotEmpty() == true!
        val modalWithPresets = schemaModal(
            schema = schemaWithPresets,
            customRenderers = renderers,
            labelTranslator = { "LBL:$it" }
        )
        expect(modalWithPresets.presetSelect).toBeNotNull()
        expect(renderer.invocations).toEqual(1)
        modalWithPresets.presetSelect!!.selectedValue = "fast"
        modalWithPresets.presetSelect!!.onSelectionChanged?.invoke("fast")
        expect(modalWithPresets.form.getData()["mode"]).toEqual("turbo")

        // schemaForm(id, ...) with explicit description, version, customRenderers, labelTranslator, initialData, showHeader
        val host = VStack()
        val inlineForm = host.schemaForm(
            id = "wave8_inline_form",
            title = "Inline Form",
            description = "Inline Desc",
            version = 4,
            layoutMode = SchemaLayoutMode.RESPONSIVE_GRID,
            initialData = mapOf("mode" to "eco"),
            labelTranslator = { "F:$it" },
            customRenderers = renderers,
            showHeader = true
        ) {
            stringField("mode", "Mode", defaultValue = "balanced")
            customField("badge", "Badge", rendererId = "wave8-badge-renderer", defaultValue = "beta")
        }
        expect(inlineForm.getData()["mode"]).toEqual("eco")
        expect(renderer.invocations).toEqual(2)

        // buildSchemaForm with customRenderers + labelTranslator
        val standaloneForm = buildSchemaForm(
            schema = schemaWithPresets,
            layoutMode = SchemaLayoutMode.COMPACT_INLINE,
            initialData = mapOf("mode" to "custom"),
            labelTranslator = { "B:$it" },
            customRenderers = renderers,
            showHeader = true
        ) {
            addClass("w8-built-form")
        }
        expect(standaloneForm.hasClass("w8-built-form")).toBe(true)
        expect(standaloneForm.getData()["mode"]).toEqual("custom")
        expect(renderer.invocations).toEqual(3)

        // schemaModal(id, ...) with non-default options and slots
        var appliedModalMap: Map<String, Any?>? = null
        var cancelledModal = false
        val idModal = schemaModal(
            id = "wave8_id_modal",
            title = "ID Modal",
            description = "ID Modal Desc",
            version = 2,
            initialData = mapOf("note" to "init-note"),
            layoutMode = SchemaLayoutMode.STACKED,
            labelTranslator = { "M:$it" },
            customRenderers = renderers,
            applyButtonText = "Confirm",
            cancelButtonText = "Abort",
            resetDefaultsButtonText = "Clear",
            showResetDefaultsButton = false,
            headerSlot = Label("Header Slot"),
            previewSlot = Label("Preview Slot"),
            validateOnApply = false,
            closeOnApply = false,
            onApply = { _, data -> appliedModalMap = data },
            onCancel = { cancelledModal = true }
        ) {
            stringField("note", "Note", required = true)
            customField("badge", "Badge", rendererId = "wave8-badge-renderer", defaultValue = "gamma")
        }
        expect(idModal.resetDefaultsButton).toBeNull()
        expect(idModal.applyButton.text).toEqual("Confirm")
        expect(idModal.cancelButton.text).toEqual("Abort")
        expect(renderer.invocations).toEqual(4)
        idModal.applyButton.triggerClick()
        expect(appliedModalMap?.get("note")).toEqual("init-note")
        idModal.cancelButton.triggerClick()
        expect(cancelledModal).toBe(true)

        // Registered descriptor + reified overloads + unregistered error path
        SchemaRegistry.register(Wave8SchemaDescriptor)
        try {
            val reifiedForm = host.schemaForm<Wave8SchemaModel>(
                initialInstance = Wave8SchemaModel("reified-x", 11),
                layoutMode = SchemaLayoutMode.TABBED,
                labelTranslator = { "R:$it" },
                showHeader = true
            ) {
                addClass("w8-reified-form")
            }
            expect(reifiedForm.hasClass("w8-reified-form")).toBe(true)
            expect(reifiedForm.getData()["title"]).toEqual("reified-x")

            var appliedModel: Wave8SchemaModel? = null
            var cancelledTyped = false
            val reifiedModal = schemaModal<Wave8SchemaModel>(
                initialInstance = Wave8SchemaModel("modal-x", 22),
                layoutMode = SchemaLayoutMode.STACKED,
                labelTranslator = { "RM:$it" },
                modalTitle = "Reified W8 Modal",
                applyButtonText = "Save",
                cancelButtonText = "Close",
                resetDefaultsButtonText = "Reset",
                headerSlot = Label("H"),
                previewSlot = Label("P"),
                validateOnApply = true,
                closeOnApply = false,
                onApply = { appliedModel = it },
                onCancel = { cancelledTyped = true }
            ) {
                addClass("w8-reified-modal")
            }
            expect(reifiedModal.hasClass("w8-reified-modal")).toBe(true)
            reifiedModal.applyButton.triggerClick()
            expect(appliedModel).toEqual(Wave8SchemaModel("modal-x", 22))
            reifiedModal.cancelButton.triggerClick()
            expect(cancelledTyped).toBe(true)

            expect {
                host.schemaForm<Wave8UnregisteredModel>()
            }.toThrow()
            expect {
                schemaModal<Wave8UnregisteredModel>()
            }.toThrow()
        } finally {
            SchemaRegistry.unregister(Wave8SchemaDescriptor.schema.id)
        }
    }
}
