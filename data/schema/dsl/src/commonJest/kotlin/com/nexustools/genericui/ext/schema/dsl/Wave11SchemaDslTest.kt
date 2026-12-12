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
import com.nexustools.genericui.ext.schema.SchemaUiRendererRegistry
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

private data class Wave11DslSettings(
    val title: String = "w11-default",
    val level: Int = 3,
    val badge: String = "bronze"
)

private object Wave11DslDescriptor : SchemaDescriptor<Wave11DslSettings> {
    override val schema: ObjectSchema = ObjectSchema(
        id = "wave11_dsl_settings",
        title = "Wave11 Settings",
        presets = listOf(
            SchemaPreset("pro", "Pro", values = mapOf("title" to "w11-pro", "level" to 9, "badge" to "gold"))
        ),
        nodes = listOf(
            StringFieldSpec("title", "Title", defaultValue = "w11-default", required = true),
            IntFieldSpec("level", "Level", defaultValue = 3, min = 1, max = 20),
            CustomFieldSpec("badge", "Badge", rendererId = "wave11-custom", defaultValue = "bronze")
        )
    )

    override fun defaultInstance(): Wave11DslSettings = Wave11DslSettings()

    override fun toValueMap(instance: Wave11DslSettings): Map<String, Any?> = linkedMapOf(
        "title" to instance.title,
        "level" to instance.level,
        "badge" to instance.badge
    )

    override fun fromValueMap(values: Map<String, Any?>): Wave11DslSettings = Wave11DslSettings(
        title = values["title"]?.toString() ?: "w11-default",
        level = (values["level"] as? Number)?.toInt() ?: 3,
        badge = values["badge"]?.toString() ?: "bronze"
    )

    override fun toBinaryValue(instance: Wave11DslSettings): BinaryValue =
        SchemaBinaryCodec.toBinaryValue(schema, toValueMap(instance))

    override fun fromBinaryValue(value: BinaryValue): Wave11DslSettings =
        fromValueMap(SchemaBinaryCodec.fromBinaryValue(schema, value))

    override fun toJson(instance: Wave11DslSettings): String =
        SchemaJsonCodec.encodeValues(schema, toValueMap(instance))

    override fun fromJson(json: String): Wave11DslSettings =
        fromValueMap(SchemaJsonCodec.decodeValues(schema, json))
}

private class Wave11FieldController(
    override val spec: CustomFieldSpec,
    labelText: String
) : SchemaFieldController() {
    override val key: String = spec.key
    override val labelComponent: Label = Label(labelText)
    override val labelHeaderContainer: HStack = HStack().also { it.addChild(labelComponent) }
    override val rootComponent: AbstractComponent = Label("w11:${spec.key}")
    override val errorLabel: Label? = null

    private val listeners = mutableListOf<(Any?) -> Unit>()
    private var currentValue: Any? = spec.defaultValue
    override var value: Any?
        get() = currentValue
        set(newValue) {
            currentValue = newValue
            listeners.toList().forEach { it(newValue) }
        }
    override var savedValue: Any? = spec.defaultValue

    override fun applyEnabledState(enabled: Boolean) {
        rootComponent.isEnabled = enabled
    }

    override fun setValueAndSaved(value: Any?) {
        currentValue = value
        savedValue = value
    }

    override fun save() {
        savedValue = currentValue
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

private class Wave11CustomRenderer : SchemaCustomFieldRenderer {
    override val rendererId: String = "wave11-custom"
    var createdCount: Int = 0

    override fun createFieldController(
        spec: CustomFieldSpec,
        initialContext: SchemaEvalContext,
        labelText: String,
        hostForm: SchemaForm
    ): SchemaFieldController {
        createdCount++
        return Wave11FieldController(spec, labelText)
    }
}

@JestSuite
val wave11SchemaDslSuite: JestSuiteNode = jestSuite("Wave11SchemaDslTest") {

    it("exercises all schemaForm, buildSchemaForm, and schemaModal overloads including reified customRenderers and modalTitle null") {
        val renderer = Wave11CustomRenderer()
        val renderers = mapOf(renderer.rendererId to renderer)
        val host = VStack()

        val rawSchema = objectSchema(
            id = "wave11_raw_schema",
            title = "Wave11 Raw Schema",
            description = "Wave11 test schema",
            version = 2
        ) {
            stringField("name", "Name", defaultValue = "alpha", required = true)
            intField("count", "Count", defaultValue = 4, min = 1, max = 10)
            customField("badge", "Badge", rendererId = "wave11-custom", defaultValue = "silver")
        }

        val form1 = host.schemaForm(
            schema = rawSchema,
            layoutMode = SchemaLayoutMode.STACKED,
            initialData = mapOf("name" to "beta", "count" to 8),
            labelTranslator = { "T:$it" },
            customRenderers = renderers,
            showHeader = true
        ) {
            addClass("w11-form-1")
        }
        expect(form1.hasClass("w11-form-1")).toBe(true)
        expect(form1.getData()["name"] as String).toEqual("beta")
        expect((form1.getData()["count"] as Number).toInt()).toBe(8)
        expect(renderer.createdCount).toBe(1)

        val form2 = host.schemaForm(
            id = "wave11_inline_schema",
            title = "Inline",
            description = "Inline description",
            version = 3,
            layoutMode = SchemaLayoutMode.COMPACT_INLINE,
            initialData = mapOf("flag" to true),
            labelTranslator = { "I:$it" },
            customRenderers = renderers,
            showHeader = true
        ) {
            booleanField("flag", "Flag", defaultValue = false)
            customField("badge", "Badge", rendererId = "wave11-custom", defaultValue = "gold")
        }
        expect(form2.getData()["flag"] as Boolean).toBe(true)
        expect(renderer.createdCount).toBe(2)

        val built = buildSchemaForm(
            schema = rawSchema,
            layoutMode = SchemaLayoutMode.RESPONSIVE_GRID,
            initialData = mapOf("count" to 6),
            labelTranslator = { "B:$it" },
            customRenderers = renderers,
            showHeader = false
        ) {
            addClass("w11-built")
        }
        expect(built.hasClass("w11-built")).toBe(true)
        expect((built.getData()["count"] as Number).toInt()).toBe(6)
        expect(renderer.createdCount).toBe(3)

        var rawApplied: Map<String, Any?>? = null
        var rawCancelled = false
        val rawModal = schemaModal(
            schema = rawSchema,
            initialData = mapOf("name" to "modal-alpha"),
            layoutMode = SchemaLayoutMode.STACKED,
            labelTranslator = { "M:$it" },
            customRenderers = renderers,
            modalTitle = "Raw Wave11 Modal",
            applyButtonText = "Save",
            cancelButtonText = "Dismiss",
            resetDefaultsButtonText = "Reset",
            showPresetSelector = false,
            showResetDefaultsButton = true,
            headerSlot = Label("Header"),
            previewSlot = Label("Preview"),
            validateOnApply = true,
            closeOnApply = true,
            onApply = { _, data -> rawApplied = data },
            onCancel = { rawCancelled = true }
        ) {
            addClass("w11-raw-modal")
        }
        expect(rawModal.hasClass("w11-raw-modal")).toBe(true)
        expect(rawModal.presetSelect).toBeNull()
        expect(rawModal.resetDefaultsButton).toBeNotNull()
        rawModal.applyButton.triggerClick()
        expect(rawApplied?.get("name") as? String).toEqual("modal-alpha")
        rawModal.cancelButton.triggerClick()
        expect(rawCancelled).toBe(true)

        val idModal = schemaModal(
            id = "wave11_id_modal",
            title = "ID Modal",
            description = "Desc",
            version = 2,
            initialData = mapOf("item" to "x"),
            layoutMode = SchemaLayoutMode.TABBED,
            labelTranslator = { "ID:$it" },
            customRenderers = renderers,
            applyButtonText = "OK",
            cancelButtonText = "No",
            resetDefaultsButtonText = "Defaults",
            showResetDefaultsButton = false,
            headerSlot = null,
            previewSlot = null,
            validateOnApply = false,
            closeOnApply = false,
            onApply = null,
            onCancel = null
        ) {
            stringField("item", "Item", defaultValue = "y")
        }
        expect(idModal.resetDefaultsButton).toBeNull()
        expect(idModal.form.getData()["item"] as String).toEqual("x")

        SchemaRegistry.register(Wave11DslDescriptor)
        try {
            val descForm = host.schemaForm(
                descriptor = Wave11DslDescriptor,
                initialInstance = Wave11DslSettings("desc-custom", 5, "platinum"),
                layoutMode = SchemaLayoutMode.STACKED,
                labelTranslator = { "D:$it" },
                customRenderers = renderers,
                showHeader = true
            ) {
                addClass("w11-desc-form")
            }
            expect(descForm.hasClass("w11-desc-form")).toBe(true)
            expect(descForm.getData()["badge"] as String).toEqual("platinum")

            SchemaUiRendererRegistry.registerCustomRenderer(renderer)
            val reifiedFormDefault = host.schemaForm<Wave11DslSettings>()
            expect(reifiedFormDefault.getData()["title"] as String).toEqual("w11-default")

            var reifiedInitRan = false
            val reifiedFormCustom = host.schemaForm<Wave11DslSettings>(
                initialInstance = Wave11DslSettings("reified-custom", 12, "diamond"),
                layoutMode = SchemaLayoutMode.RESPONSIVE_GRID,
                labelTranslator = { "RC:$it" },
                customRenderers = renderers,
                showHeader = true
            ) {
                reifiedInitRan = true
                addClass("w11-reified-form")
            }
            expect(reifiedInitRan).toBe(true)
            expect(reifiedFormCustom.hasClass("w11-reified-form")).toBe(true)
            expect(reifiedFormCustom.getData()["badge"] as String).toEqual("diamond")
            expect((reifiedFormCustom.getData()["level"] as Number).toInt()).toBe(12)

            var descApplied: Wave11DslSettings? = null
            var descCancelled = false
            val descModal = schemaModal(
                descriptor = Wave11DslDescriptor,
                initialInstance = Wave11DslSettings("desc-modal", 7, "silver"),
                layoutMode = SchemaLayoutMode.STACKED,
                labelTranslator = { "DM:$it" },
                customRenderers = renderers,
                modalTitle = "Desc Modal",
                applyButtonText = "Apply",
                cancelButtonText = "Cancel",
                resetDefaultsButtonText = "Reset",
                headerSlot = Label("DH"),
                previewSlot = Label("DP"),
                validateOnApply = true,
                closeOnApply = false,
                onApply = { descApplied = it },
                onCancel = { descCancelled = true }
            ) {
                addClass("w11-desc-modal")
            }
            expect(descModal.hasClass("w11-desc-modal")).toBe(true)
            descModal.applyButton.triggerClick()
            expect(descApplied).toEqual(Wave11DslSettings("desc-modal", 7, "silver"))
            descModal.cancelButton.triggerClick()
            expect(descCancelled).toBe(true)

            val reifiedModalDefault = schemaModal<Wave11DslSettings>()
            expect(reifiedModalDefault.title).toEqual("Wave11 Settings")
            expect(reifiedModalDefault.form.getData()["title"] as String).toEqual("w11-default")

            var reifiedApplied: Wave11DslSettings? = null
            var reifiedCancelled = false
            val reifiedModalCustom = schemaModal<Wave11DslSettings>(
                initialInstance = Wave11DslSettings("reified-modal", 15, "emerald"),
                layoutMode = SchemaLayoutMode.TABBED,
                labelTranslator = { "RM:$it" },
                customRenderers = renderers,
                modalTitle = null,
                applyButtonText = "Done",
                cancelButtonText = "Back",
                resetDefaultsButtonText = "Clear",
                headerSlot = Label("RH"),
                previewSlot = Label("RP"),
                validateOnApply = false,
                closeOnApply = true,
                onApply = { reifiedApplied = it },
                onCancel = { reifiedCancelled = true }
            ) {
                addClass("w11-reified-modal")
            }
            expect(reifiedModalCustom.hasClass("w11-reified-modal")).toBe(true)
            expect(reifiedModalCustom.title).toEqual("Wave11 Settings")
            reifiedModalCustom.applyButton.triggerClick()
            expect(reifiedApplied).toEqual(Wave11DslSettings("reified-modal", 15, "emerald"))
            reifiedModalCustom.cancelButton.triggerClick()
            expect(reifiedCancelled).toBe(true)

            expect(host.children.size).toBe(5)
        } finally {
            SchemaUiRendererRegistry.unregisterCustomRenderer(renderer.rendererId)
            SchemaRegistry.unregister(Wave11DslDescriptor.schema.id)
        }
    }
}
