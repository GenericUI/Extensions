package com.nexustools.genericui.ext.schema

import com.nexustools.genericui.component.form.NumberField
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.BooleanFieldSpec
import com.nexustools.knode.schema.CompoundNumberFieldSpec
import com.nexustools.knode.schema.IntFieldSpec
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.OrderedMultiSelectFieldSpec
import com.nexustools.knode.schema.PolymorphicRowListFieldSpec
import com.nexustools.knode.schema.SchemaAsyncGroupSpec
import com.nexustools.knode.schema.SchemaAsyncResult
import com.nexustools.knode.schema.SchemaBinaryCodec
import com.nexustools.knode.schema.SchemaColorConverter
import com.nexustools.knode.schema.SchemaConstraintTarget
import com.nexustools.knode.schema.SchemaDescriptor
import com.nexustools.knode.schema.SchemaFilterValue
import com.nexustools.knode.schema.SchemaIndexedGroupSpec
import com.nexustools.knode.schema.SchemaJsonCodec
import com.nexustools.knode.schema.SchemaOption
import com.nexustools.knode.schema.SchemaPreset
import com.nexustools.knode.schema.SchemaRegistry
import com.nexustools.knode.schema.SchemaRowVariantSpec
import com.nexustools.knode.schema.SchemaSeparatorSpec
import com.nexustools.knode.schema.SchemaValueCodec
import com.nexustools.knode.schema.SelectFieldSpec
import com.nexustools.knode.schema.StringFieldSpec

private data class W13ConfigModel(
    val name: String = "w13-default",
    val count: Int = 5,
    val active: Boolean = false
)

private data class W13UnregisteredModel(val x: String = "u")

private object W13ConfigDescriptor : SchemaDescriptor<W13ConfigModel> {
    override val schema: ObjectSchema = ObjectSchema(
        id = "w13_config_model",
        title = "W13 Config",
        presets = listOf(
            SchemaPreset("fast", "Fast", values = mapOf("name" to "w13-fast", "count" to 12, "active" to true))
        ),
        nodes = listOf(
            StringFieldSpec("name", "Name", defaultValue = "w13-default", required = true),
            IntFieldSpec("count", "Count", defaultValue = 5, min = 1, max = 100),
            BooleanFieldSpec("active", "Active", defaultValue = false)
        )
    )

    override fun defaultInstance(): W13ConfigModel = W13ConfigModel()

    override fun toValueMap(instance: W13ConfigModel): Map<String, Any?> = linkedMapOf(
        "name" to instance.name,
        "count" to instance.count,
        "active" to instance.active
    )

    override fun fromValueMap(values: Map<String, Any?>): W13ConfigModel = W13ConfigModel(
        name = values["name"]?.toString() ?: "w13-default",
        count = (values["count"] as? Number)?.toInt() ?: 5,
        active = (values["active"] as? Boolean) ?: false
    )

    override fun toBinaryValue(instance: W13ConfigModel): BinaryValue =
        SchemaBinaryCodec.toBinaryValue(schema, toValueMap(instance))

    override fun fromBinaryValue(value: BinaryValue): W13ConfigModel =
        fromValueMap(SchemaBinaryCodec.fromBinaryValue(schema, value))

    override fun toJson(instance: W13ConfigModel): String =
        SchemaJsonCodec.encodeValues(schema, toValueMap(instance))

    override fun fromJson(json: String): W13ConfigModel =
        fromValueMap(SchemaJsonCodec.decodeValues(schema, json))
}

private fun w13CollectTree(root: AbstractComponent): List<AbstractComponent> {
    val out = mutableListOf<AbstractComponent>()
    fun walk(node: AbstractComponent) {
        out.add(node)
        if (node is AbstractContainer) {
            for (c in node.children) walk(c)
        }
    }
    walk(root)
    return out
}

@JestSuite
val wave13SchemaCoverageSuite: JestSuiteNode = jestSuite("Wave13SchemaCoverage") {

    it("covers SchemaExtension, SchemaModal properties and reified helpers, SchemaForm bindDataClass/toDataClass/separator/queryFilterRefs, and field controller edge paths", timeoutMs = 15_000L) {
        // 1. SchemaExtension.install() when externalColorConverter was replaced
        val prevConverter = SchemaValueCodec.externalColorConverter()
        val dummyConverter = object : SchemaColorConverter {
            override fun canConvert(value: Any): Boolean = false
            override fun toRgbaComponents(value: Any): IntArray? = null
            override fun fromRgbaComponents(r: Int, g: Int, b: Int, a: Int): Any = Any()
        }
        try {
            SchemaValueCodec.registerExternalColorConverter(dummyConverter)
            SchemaExtension.install()
            expect(SchemaValueCodec.externalColorConverter() !== dummyConverter).toBe(true)
        } finally {
            if (prevConverter != null) {
                SchemaValueCodec.registerExternalColorConverter(prevConverter)
            }
        }

        // 2. SchemaExtension.createForm<T>, createModal<T>, SchemaModal.forData<T>, SchemaForm.bindDataClass / toDataClass
        SchemaRegistry.register(W13ConfigDescriptor)
        try {
            val reifiedForm = SchemaExtension.createForm<W13ConfigModel>(
                initialInstance = W13ConfigModel("custom-name", 20, true),
                layoutMode = SchemaLayoutMode.COMPACT_INLINE,
                showHeader = true
            )
            expect(reifiedForm.toDataClass<W13ConfigModel>()).toEqual(W13ConfigModel("custom-name", 20, true))

            reifiedForm.bindDataClass(W13ConfigDescriptor, W13ConfigModel("bound-saved", 30, false))
            expect(reifiedForm.findField("name")?.isChanged).toBe(false)
            reifiedForm.bindDataClass(W13ConfigDescriptor, W13ConfigModel("bound-dirty", 35, true), markAsSaved = false)
            expect(reifiedForm.findField("name")?.isChanged).toBe(true)
            reifiedForm.bindDataClass<W13ConfigModel>(W13ConfigModel("reified-bound", 40, false), markAsSaved = true)
            expect(reifiedForm.toDataClass(W13ConfigDescriptor)).toEqual(W13ConfigModel("reified-bound", 40, false))

            var appliedModel: W13ConfigModel? = null
            var cancelledModal = false
            val reifiedModal = SchemaExtension.createModal<W13ConfigModel>(
                initialInstance = W13ConfigModel("modal-init", 9, true),
                layoutMode = SchemaLayoutMode.STACKED,
                modalTitle = null,
                onApply = { appliedModel = it },
                onCancel = { cancelledModal = true }
            )
            // Cover SchemaModal property getters/setters
            expect(reifiedModal.schema.id).toEqual("w13_config_model")
            expect(reifiedModal.layoutMode).toEqual(SchemaLayoutMode.STACKED)
            expect(reifiedModal.labelTranslator).toBeNull()
            expect(reifiedModal.validateOnApply).toBe(true)
            expect(reifiedModal.closeOnApply).toBe(true)
            expect(reifiedModal.onApply != null).toBe(true)
            expect(reifiedModal.onCancel != null).toBe(true)

            reifiedModal.applyButton.triggerClick()
            expect(appliedModel).toEqual(W13ConfigModel("modal-init", 9, true))
            reifiedModal.cancelButton.triggerClick()
            expect(cancelledModal).toBe(true)

            val directModal = SchemaModal.forData<W13ConfigModel>()
            val origApply = directModal.onApply
            val origCancel = directModal.onCancel
            var hookOverrideHit = false
            directModal.onApply = { f, data -> origApply?.invoke(f, data); hookOverrideHit = true }
            directModal.onCancel = { f -> origCancel?.invoke(f) }
            directModal.applyButton.triggerClick()
            expect(hookOverrideHit).toBe(true)

            // Unregistered model throws IllegalStateException
            var threwCreateForm = false
            try { SchemaExtension.createForm<W13UnregisteredModel>() } catch (_: IllegalStateException) { threwCreateForm = true }
            expect(threwCreateForm).toBe(true)

            var threwCreateModal = false
            try { SchemaExtension.createModal<W13UnregisteredModel>() } catch (_: IllegalStateException) { threwCreateModal = true }
            expect(threwCreateModal).toBe(true)

            var threwForData = false
            try { SchemaModal.forData<W13UnregisteredModel>() } catch (_: IllegalStateException) { threwForData = true }
            expect(threwForData).toBe(true)

            var threwBind = false
            try { reifiedForm.bindDataClass<W13UnregisteredModel>(W13UnregisteredModel()) } catch (_: IllegalStateException) { threwBind = true }
            expect(threwBind).toBe(true)

            var threwToData = false
            try { reifiedForm.toDataClass<W13UnregisteredModel>() } catch (_: IllegalStateException) { threwToData = true }
            expect(threwToData).toBe(true)
        } finally {
            SchemaRegistry.unregister(W13ConfigDescriptor.schema.id)
        }

        // 3. SchemaForm with SchemaSeparatorSpec, OrderedMultiSelect relative .field filter, CompoundNumber min-only/max-only, Select LABEL constraint, SchemaSeparatorController.errorLabel
        val edgeSchema = ObjectSchema(
            id = "w13_edge_schema",
            title = "W13 Edge",
            nodes = listOf(
                StringFieldSpec("refField", "Ref", defaultValue = "abc"),
                OrderedMultiSelectFieldSpec(
                    key = "oms",
                    label = "OMS",
                    staticOptions = listOf(SchemaOption("o1", "One"), SchemaOption("o2", "Two")),
                    queryFilterRefs = mapOf("f" to SchemaFilterValue.FieldRef(".refField"))
                ),
                CompoundNumberFieldSpec(
                    key = "minOnly",
                    label = "Min Only",
                    unitLabels = listOf("u"),
                    radices = listOf(1.0),
                    min = 10.0,
                    max = null,
                    defaultValue = 20.0
                ),
                CompoundNumberFieldSpec(
                    key = "maxOnly",
                    label = "Max Only",
                    unitLabels = listOf("u"),
                    radices = listOf(1.0),
                    min = null,
                    max = 50.0,
                    defaultValue = 20.0
                ),
                SelectFieldSpec(
                    key = "sel",
                    label = "Sel",
                    defaultValue = "a",
                    staticOptions = listOf(SchemaOption("a", "Alpha"))
                ),
                PolymorphicRowListFieldSpec(
                    key = "poly",
                    label = "Poly",
                    defaultValue = listOf(listOf("v1", "val1")),
                    variants = listOf(
                        SchemaRowVariantSpec(
                            id = "v1",
                            label = "V1",
                            slotFields = listOf(StringFieldSpec("s", "S", defaultValue = "d"))
                        )
                    )
                ),
                SchemaIndexedGroupSpec(
                    key = "idx",
                    label = "Idx",
                    count = 1,
                    children = listOf(BooleanFieldSpec("b", "B", defaultValue = true))
                ),
                SchemaAsyncGroupSpec(
                    key = "async",
                    label = "Async",
                    loader = { SchemaAsyncResult.resolved(listOf(StringFieldSpec("x", "X", defaultValue = "y"))) }
                ),
                SchemaSeparatorSpec("sep", "Section")
            )
        )
        val edgeForm = SchemaForm(edgeSchema)
        edgeForm.setData(mapOf("sep" to "ignored", "refField" to "next"), markAsSaved = true)

        val sepCtrl = edgeForm.findField("sep") as SchemaSeparatorController
        expect(sepCtrl.errorLabel).toBeNull()

        val minCtrl = edgeForm.findField("minOnly") as CompoundNumberSchemaFieldController
        val minNf = w13CollectTree(minCtrl.rootComponent).filterIsInstance<NumberField>().first()
        minNf.value = "-5"
        minNf.onValueChanged?.invoke("-5")
        expect(minCtrl.value).toBe(10.0)

        val maxCtrl = edgeForm.findField("maxOnly") as CompoundNumberSchemaFieldController
        val maxNf = w13CollectTree(maxCtrl.rootComponent).filterIsInstance<NumberField>().first()
        maxNf.value = "999"
        maxNf.onValueChanged?.invoke("999")
        expect(maxCtrl.value).toBe(50.0)

        val selCtrl = edgeForm.findField("sel") as SelectSchemaFieldController
        selCtrl.applyConstraint(SchemaConstraintTarget.LABEL, "New Sel Label")
        expect(selCtrl.labelComponent.text).toEqual("New Sel Label")
    }
}
