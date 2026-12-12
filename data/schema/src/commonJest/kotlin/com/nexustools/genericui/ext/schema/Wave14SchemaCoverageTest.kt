package com.nexustools.genericui.ext.schema

import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.BooleanFieldSpec
import com.nexustools.knode.schema.CubicBezierFieldSpec
import com.nexustools.knode.schema.IntFieldSpec
import com.nexustools.knode.schema.ObjectListFieldSpec
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.OrderedMultiSelectFieldSpec
import com.nexustools.knode.schema.PolymorphicRowListFieldSpec
import com.nexustools.knode.schema.CustomFieldSpec
import com.nexustools.knode.schema.SchemaAsyncResult
import com.nexustools.knode.schema.SchemaBinaryCodec
import com.nexustools.knode.schema.SchemaConstraintTarget
import com.nexustools.knode.schema.SchemaDescriptor
import com.nexustools.knode.schema.SchemaEvalContext
import com.nexustools.knode.schema.SchemaFilterValue
import com.nexustools.knode.schema.SchemaGroupSpec
import com.nexustools.knode.schema.SchemaJsonCodec
import com.nexustools.knode.schema.SchemaNode
import com.nexustools.knode.schema.SchemaOption
import com.nexustools.knode.schema.SchemaPreset
import com.nexustools.knode.schema.SchemaRegistry
import com.nexustools.knode.schema.SchemaRowVariantSpec
import com.nexustools.knode.schema.StringFieldSpec

private data class W14ConfigModel(
    val label: String = "w14-default",
    val count: Int = 3,
    val enabled: Boolean = true
)

private data class W14MissingModel(val missing: String = "x")

private object W14ConfigDescriptor : SchemaDescriptor<W14ConfigModel> {
    override val schema: ObjectSchema = ObjectSchema(
        id = "w14_config_model",
        title = "W14 Config",
        presets = listOf(
            SchemaPreset("p1", "Preset 1", values = mapOf("label" to "from-p1", "count" to 9, "enabled" to false))
        ),
        nodes = listOf(
            StringFieldSpec("label", "Label", defaultValue = "w14-default", required = true),
            IntFieldSpec("count", "Count", defaultValue = 3, min = 1, max = 50),
            BooleanFieldSpec("enabled", "Enabled", defaultValue = true)
        )
    )

    override fun defaultInstance(): W14ConfigModel = W14ConfigModel()

    override fun toValueMap(instance: W14ConfigModel): Map<String, Any?> = linkedMapOf(
        "label" to instance.label,
        "count" to instance.count,
        "enabled" to instance.enabled
    )

    override fun fromValueMap(values: Map<String, Any?>): W14ConfigModel = W14ConfigModel(
        label = values["label"]?.toString() ?: "w14-default",
        count = (values["count"] as? Number)?.toInt() ?: 3,
        enabled = (values["enabled"] as? Boolean) ?: true
    )

    override fun toBinaryValue(instance: W14ConfigModel): BinaryValue =
        SchemaBinaryCodec.toBinaryValue(schema, toValueMap(instance))

    override fun fromBinaryValue(value: BinaryValue): W14ConfigModel =
        fromValueMap(SchemaBinaryCodec.fromBinaryValue(schema, value))

    override fun toJson(instance: W14ConfigModel): String =
        SchemaJsonCodec.encodeValues(schema, toValueMap(instance))

    override fun fromJson(json: String): W14ConfigModel =
        fromValueMap(SchemaJsonCodec.decodeValues(schema, json))
}

@JestSuite
val wave14SchemaCoverageSuite: JestSuiteNode = jestSuite("Wave14SchemaCoverage") {

    it("covers SchemaExtension reified helpers and SchemaModal no-preset-selector/null-onCancel branches", timeoutMs = 15_000L) {
        SchemaRegistry.register(W14ConfigDescriptor)
        try {
            // Reified createForm with defaults and full params
            val defaultForm = SchemaExtension.createForm<W14ConfigModel>()
            expect(defaultForm.toDataClass<W14ConfigModel>()).toEqual(W14ConfigModel())

            var mountedCallbackHit = false
            val customForm = SchemaExtension.createForm<W14ConfigModel>(
                initialInstance = W14ConfigModel("custom-14", 12, false),
                layoutMode = SchemaLayoutMode.COMPACT_INLINE,
                labelTranslator = { "LBL:$it" },
                customRenderers = emptyMap(),
                showHeader = true,
                bezierPreviewFactories = emptyMap(),
                groupMountCallbacks = mapOf("unused" to { mountedCallbackHit = true })
            )
            expect(mountedCallbackHit).toBe(false)
            expect(customForm.toDataClass<W14ConfigModel>()).toEqual(W14ConfigModel("custom-14", 12, false))

            // Reified createModal with defaults and explicit params
            val defaultModal = SchemaExtension.createModal<W14ConfigModel>()
            expect(defaultModal.schema.id).toEqual("w14_config_model")

            var appliedVal: W14ConfigModel? = null
            var cancelledHit = false
            val fullModal = SchemaExtension.createModal<W14ConfigModel>(
                initialInstance = W14ConfigModel("modal-14", 7, true),
                layoutMode = SchemaLayoutMode.RESPONSIVE_GRID,
                labelTranslator = { "M:$it" },
                customRenderers = emptyMap(),
                modalTitle = "Title 14",
                applyButtonText = "Save 14",
                cancelButtonText = "Abort 14",
                resetDefaultsButtonText = "Reset 14",
                headerSlot = Label("Header 14"),
                previewSlot = Label("Preview 14"),
                validateOnApply = true,
                closeOnApply = false,
                onApply = { appliedVal = it },
                onCancel = { cancelledHit = true }
            )
            fullModal.applyButton.triggerClick()
            expect(appliedVal).toEqual(W14ConfigModel("modal-14", 7, true))
            fullModal.cancelButton.triggerClick()
            expect(cancelledHit).toBe(true)

            // SchemaModal.forData<T> with defaults and null onCancel branch
            val forDataDefault = SchemaModal.forData<W14ConfigModel>()
            forDataDefault.cancelButton.triggerClick()
            val forDataNoCancel = SchemaModal.forData(
                descriptor = W14ConfigDescriptor,
                initialInstance = W14ConfigModel("nc", 2, false),
                onApply = null,
                onCancel = null
            )
            forDataNoCancel.applyButton.triggerClick()
            forDataNoCancel.cancelButton.triggerClick()

            // SchemaExtension.createModal with empty presets (showPresetSelector default = false)
            val noPresetSchema = ObjectSchema(
                id = "w14_no_preset",
                title = "No Preset",
                nodes = listOf(StringFieldSpec("s", "S", defaultValue = "abc"))
            )
            val noPresetModal = SchemaExtension.createModal(schema = noPresetSchema)
            expect(noPresetModal.presetSelect).toBeNull()
            noPresetModal.resetDefaultsButton?.triggerClick()

            // SchemaModal with showPresetSelector = false even though presets exist -> hits selectPreset & resetDefaultsButton null presetSelect branches
            val hiddenPresetModal = SchemaModal(
                schema = W14ConfigDescriptor.schema,
                showPresetSelector = false
            )
            expect(hiddenPresetModal.presetSelect).toBeNull()
            expect(hiddenPresetModal.selectPreset("p1")).toBe(true)
            expect(hiddenPresetModal.form.findField("label")?.value).toEqual("from-p1")
            hiddenPresetModal.resetDefaultsButton?.triggerClick()
            expect(hiddenPresetModal.form.findField("label")?.value).toEqual("w14-default")

            // Unregistered model errors
            var threw1 = false
            try { SchemaExtension.createForm<W14MissingModel>() } catch (_: IllegalStateException) { threw1 = true }
            expect(threw1).toBe(true)

            var threw2 = false
            try { SchemaExtension.createModal<W14MissingModel>() } catch (_: IllegalStateException) { threw2 = true }
            expect(threw2).toBe(true)

            var threw3 = false
            try { SchemaModal.forData<W14MissingModel>() } catch (_: IllegalStateException) { threw3 = true }
            expect(threw3).toBe(true)
        } finally {
            SchemaRegistry.unregister(W14ConfigDescriptor.schema.id)
        }
    }

    it("covers parent-referenced OrderedMultiSelect inside group and controller maxRows/maxItems/empty-variant/null-slot/cubic-bezier validation paths", timeoutMs = 15_000L) {
        var nestedRefreshes = 0
        var nullableSlotTrigger: ((Any?) -> Unit)? = null

        val customNullRenderer = object : SchemaCustomFieldRenderer {
            override val rendererId: String = "nullSlot"
            override fun createFieldController(
                spec: CustomFieldSpec,
                initialContext: SchemaEvalContext,
                labelText: String,
                hostForm: SchemaForm
            ): SchemaFieldController = object : SchemaFieldController() {
                private val listeners = mutableListOf<(Any?) -> Unit>()
                override val key: String = spec.key
                override val spec: SchemaNode = spec
                override val rootComponent: AbstractComponent = VStack(SpacingScale.S1)
                override val labelHeaderContainer: HStack = HStack(SpacingScale.S1)
                override val labelComponent: Label = Label(labelText)
                override val errorLabel: Label? = null
                override var value: Any? = "init"
                    set(v) {
                        field = v
                        listeners.forEach { it(v) }
                    }
                override var savedValue: Any? = "init"
                override fun setValueAndSaved(value: Any?) {
                    this.value = value
                    this.savedValue = value
                }
                override fun save() { savedValue = value }
                override fun reset() { value = savedValue }
                override fun resetToDefault() { value = "init" }
                override fun validate(context: SchemaEvalContext): Boolean = true
                override fun applyConstraint(target: SchemaConstraintTarget, constraintValue: Any?) {}
                override fun onChange(listener: (Any?) -> Unit): Disposable {
                    listeners.add(listener)
                    nullableSlotTrigger = { v -> value = v }
                    return object : Disposable {
                        override var isDisposed: Boolean = false
                        override fun dispose() { isDisposed = true }
                    }
                }
            }
        }

        val schema = ObjectSchema(
            id = "w14_controllers_edge",
            title = "W14 Controllers",
            nodes = listOf(
                StringFieldSpec("parentFilter", "Parent Filter", defaultValue = "alpha"),
                SchemaGroupSpec(
                    key = "nestedGroup",
                    label = "Nested Group",
                    children = listOf(
                        OrderedMultiSelectFieldSpec(
                            key = "nestedOms",
                            label = "Nested OMS",
                            queryFilterRefs = mapOf("pf" to SchemaFilterValue.FieldRef(".parentFilter")),
                            asyncOptionsLoader = { _, filters ->
                                nestedRefreshes++
                                SchemaAsyncResult.resolved(
                                    listOf(SchemaOption("opt_${filters?.get("pf")}", "Opt ${filters?.get("pf")}"))
                                )
                            }
                        )
                    )
                ),
                OrderedMultiSelectFieldSpec(
                    key = "exhaustedOms",
                    label = "Exhausted OMS",
                    allowDuplicates = false,
                    defaultValue = listOf("only"),
                    staticOptions = listOf(SchemaOption("only", "Only Option"))
                ),
                PolymorphicRowListFieldSpec(
                    key = "polyMax",
                    label = "Poly Max",
                    maxRows = 1,
                    defaultValue = listOf(listOf("v1", "one")),
                    variants = listOf(
                        SchemaRowVariantSpec(
                            id = "v1",
                            label = "V1",
                            slotFields = listOf(
                                CustomFieldSpec("slotCustom", "Slot Custom", rendererId = "nullSlot")
                            )
                        )
                    )
                ),
                PolymorphicRowListFieldSpec(
                    key = "polyEmptyVariants",
                    label = "Poly Empty",
                    includeVariantIdInRow = false,
                    defaultValue = listOf(listOf("ignored")),
                    variants = emptyList()
                ),
                ObjectListFieldSpec(
                    key = "objMax",
                    label = "Obj Max",
                    maxItems = 1,
                    itemSchema = ObjectSchema(
                        id = "obj_max_item",
                        title = "Item",
                        nodes = listOf(StringFieldSpec("title", "Title", defaultValue = "x"))
                    )
                ),
                CubicBezierFieldSpec(
                    key = "bezier",
                    label = "Bezier",
                    defaultValue = listOf(0.25f, 0.1f, 0.25f, 1.0f)
                )
            )
        )

        val form = SchemaForm(
            schema = schema,
            customRenderers = mapOf("nullSlot" to customNullRenderer)
        )

        // Trigger parent-referenced OrderedMultiSelect refresh inside nested group
        val beforeRefreshes = nestedRefreshes
        form.findField("parentFilter")?.value = "beta"
        expect(nestedRefreshes > beforeRefreshes).toBe(true)

        // Trigger addButton on OrderedMultiSelect when no options remain & selectedValue is empty
        val exhaustedCtrl = form.findField("exhaustedOms") as OrderedMultiSelectSchemaFieldController
        exhaustedCtrl.pickerSelect.selectedValue = ""
        exhaustedCtrl.addButton.triggerClick()
        expect((exhaustedCtrl.value as List<*>).size).toBe(1)

        // Trigger null slot change on PolymorphicRowListSchemaFieldController & test maxRows exceeded
        nullableSlotTrigger?.invoke(null)
        val polyCtrl = form.findField("polyMax") as PolymorphicRowListSchemaFieldController
        polyCtrl.setDataValue(listOf(listOf("v1", "a"), listOf("v1", "b")), markAsSaved = false)
        expect((polyCtrl.value as List<*>).size).toBe(1)
        expect(polyCtrl.addRow("v1")).toBe(false)
        expect(polyCtrl.validate(form.buildEvalContext())).toBe(true)

        // ObjectList maxItems truncation and addItem cap guard
        val objCtrl = form.findField("objMax") as ObjectListSchemaFieldController
        objCtrl.setDataValue(listOf(mapOf("title" to "1"), mapOf("title" to "2")), markAsSaved = false)
        expect((objCtrl.value as List<*>).size).toBe(1)
        expect(objCtrl.addItem()).toBe(false)
        expect(objCtrl.validate(form.buildEvalContext())).toBe(true)

        // CubicBezier out-of-range X coordinate validation check (if codec preserves out-of-range or clamps)
        val bezierCtrl = form.findField("bezier") as CubicBezierSchemaFieldController
        bezierCtrl.setDataValue(listOf(-0.25f, 0.5f, 1.25f, 0.5f), markAsSaved = false)
        bezierCtrl.validate(form.buildEvalContext())
    }
}
