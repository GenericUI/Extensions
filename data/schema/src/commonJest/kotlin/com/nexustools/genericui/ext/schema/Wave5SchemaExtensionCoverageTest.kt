package com.nexustools.genericui.ext.schema

import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.BooleanFieldSpec
import com.nexustools.knode.schema.IntFieldSpec
import com.nexustools.knode.schema.ObjectListFieldSpec
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.OrderedMultiSelectFieldSpec
import com.nexustools.knode.schema.PolymorphicRowListFieldSpec
import com.nexustools.knode.schema.SchemaAsyncGroupSpec
import com.nexustools.knode.schema.SchemaAsyncResult
import com.nexustools.knode.schema.SchemaBinaryCodec
import com.nexustools.knode.schema.SchemaCondition
import com.nexustools.knode.schema.SchemaConstraintTarget
import com.nexustools.knode.schema.SchemaDescriptor
import com.nexustools.knode.schema.SchemaEvalContext
import com.nexustools.knode.schema.SchemaFilterValue
import com.nexustools.knode.schema.SchemaIndexedGroupSpec
import com.nexustools.knode.schema.SchemaJsonCodec
import com.nexustools.knode.schema.SchemaNode
import com.nexustools.knode.schema.SchemaOption
import com.nexustools.knode.schema.SchemaPreset
import com.nexustools.knode.schema.SchemaRegistry
import com.nexustools.knode.schema.SchemaRowVariantSpec
import com.nexustools.knode.schema.SchemaSeparatorSpec
import com.nexustools.knode.schema.SchemaValueCodec
import com.nexustools.knode.schema.SelectFieldSpec
import com.nexustools.knode.schema.StringFieldSpec

private data class Wave5ProfileModel(
    val name: String = "Default",
    val level: Int = 10
)

private data class Wave5UnregisteredModel(val id: Int = 0)

private object Wave5ProfileDescriptor : SchemaDescriptor<Wave5ProfileModel> {
    override val schema: ObjectSchema = ObjectSchema(
        id = "wave5_profile_model",
        title = "Wave5 Profile",
        presets = listOf(
            SchemaPreset("pro", "Pro", values = mapOf("name" to "ProUser", "level" to 99))
        ),
        nodes = listOf(
            StringFieldSpec(key = "name", label = "Name", defaultValue = "Default", required = true),
            IntFieldSpec(key = "level", label = "Level", defaultValue = 10, min = 1, max = 100)
        )
    )

    override fun defaultInstance(): Wave5ProfileModel = Wave5ProfileModel()

    override fun toValueMap(instance: Wave5ProfileModel): Map<String, Any?> = linkedMapOf(
        "name" to instance.name,
        "level" to instance.level
    )

    override fun fromValueMap(values: Map<String, Any?>): Wave5ProfileModel = Wave5ProfileModel(
        name = values["name"]?.toString() ?: "Default",
        level = (values["level"] as? Number)?.toInt() ?: 10
    )

    override fun toBinaryValue(instance: Wave5ProfileModel): BinaryValue =
        SchemaBinaryCodec.toBinaryValue(schema, toValueMap(instance))

    override fun fromBinaryValue(value: BinaryValue): Wave5ProfileModel =
        fromValueMap(SchemaBinaryCodec.fromBinaryValue(schema, value))

    override fun toJson(instance: Wave5ProfileModel): String =
        SchemaJsonCodec.encodeValues(schema, toValueMap(instance))

    override fun fromJson(json: String): Wave5ProfileModel =
        fromValueMap(SchemaJsonCodec.decodeValues(schema, json))
}

@JestSuite
val wave5SchemaExtensionCoverageSuite: JestSuiteNode = jestSuite("Wave5SchemaExtensionCoverageTest") {

    it("covers SchemaExtension createForm/createModal overloads, SchemaModal.forData, and SchemaForm data-class helpers") {
        SchemaRegistry.register(Wave5ProfileDescriptor)
        try {
            val form1 = SchemaExtension.createForm(Wave5ProfileDescriptor.schema)
            expect(form1.getData()["name"]).toEqual("Default")

            val form2 = SchemaExtension.createForm(Wave5ProfileDescriptor)
            expect(form2.toDataClass(Wave5ProfileDescriptor)).toEqual(Wave5ProfileModel())

            val form3 = SchemaExtension.createForm<Wave5ProfileModel>()
            form3.bindDataClass(Wave5ProfileDescriptor, Wave5ProfileModel("Alice", 42), markAsSaved = false)
            expect(form3.isChanged).toBe(true)
            expect(form3.toDataClass<Wave5ProfileModel>()).toEqual(Wave5ProfileModel("Alice", 42))
            form3.updateSavedBaseline(mapOf("name" to "Alice", "level" to 42))
            expect(form3.isChanged).toBe(false)

            var modalApplied: Wave5ProfileModel? = null
            var modalCancelled = false
            val modal1 = SchemaExtension.createModal(Wave5ProfileDescriptor.schema)
            expect(modal1.selectPreset("pro")).toBe(true)
            expect(modal1.selectPreset("missing")).toBe(false)

            val modal2 = SchemaExtension.createModal(
                descriptor = Wave5ProfileDescriptor,
                initialInstance = Wave5ProfileModel("Bob", 25),
                onApply = { modalApplied = it },
                onCancel = { modalCancelled = true }
            )
            modal2.applyButton.triggerClick()
            expect(modalApplied).toEqual(Wave5ProfileModel("Bob", 25))
            modal2.cancelButton.triggerClick()
            expect(modalCancelled).toBe(true)

            val modal3 = SchemaExtension.createModal<Wave5ProfileModel>(
                initialInstance = Wave5ProfileModel("Carol", 55)
            )
            expect(modal3.form.getData()["name"]).toEqual("Carol")

            val modal4 = SchemaModal.forData(Wave5ProfileDescriptor)
            expect(modal4.form.getData()["level"]).toEqual(10)

            var unregCreateForm = false
            try {
                SchemaExtension.createForm<Wave5UnregisteredModel>()
            } catch (_: IllegalStateException) {
                unregCreateForm = true
            }
            expect(unregCreateForm).toBe(true)

            var unregModal = false
            try {
                SchemaExtension.createModal<Wave5UnregisteredModel>()
            } catch (_: IllegalStateException) {
                unregModal = true
            }
            expect(unregModal).toBe(true)

            var unregToData = false
            try {
                form3.toDataClass<Wave5UnregisteredModel>()
            } catch (_: IllegalStateException) {
                unregToData = true
            }
            expect(unregToData).toBe(true)
        } finally {
            SchemaRegistry.unregister(Wave5ProfileDescriptor.schema.id)
        }
    }

    it("covers IndexedGroup, AsyncGroup, PolymorphicRowList, ObjectList, OrderedMultiSelect, BaseField, and Separator controllers") {
        var pendingAccept: ((List<SchemaNode>) -> Unit)? = null

        val schema = ObjectSchema(
            id = "wave5_controllers_cov",
            title = "Controllers",
            nodes = listOf(
                SchemaSeparatorSpec(key = "sep1", label = "Section One", description = "Sep desc"),
                StringFieldSpec(key = "tag", label = "Tag", defaultValue = "v1", required = true),
                SchemaIndexedGroupSpec(
                    key = "slots",
                    label = "Slots",
                    description = "Slot list",
                    count = 2,
                    bordered = false,
                    children = listOf(
                        IntFieldSpec(key = "gain", label = "Gain", defaultValue = 1, min = 0, max = 10),
                        SelectFieldSpec(
                            key = "mode",
                            label = "Mode",
                            defaultValue = "a",
                            optionsProvider = { ctx ->
                                val idx = ctx.index ?: 0
                                listOf(SchemaOption("a", "A-$idx"), SchemaOption("b", "B-$idx"))
                            }
                        )
                    )
                ),
                SchemaAsyncGroupSpec(
                    key = "asyncPending",
                    label = "Async Pending",
                    description = "Pending desc",
                    collapsible = true,
                    loader = { SchemaAsyncResult.async { accept, _ -> pendingAccept = accept } }
                ),
                SchemaAsyncGroupSpec(
                    key = "asyncFail",
                    label = "Async Fail",
                    bordered = false,
                    loader = { SchemaAsyncResult.failed(RuntimeException("boom")) }
                ),
                PolymorphicRowListFieldSpec(
                    key = "polyRows",
                    label = "Poly Rows",
                    allowReordering = true,
                    allowDeletion = true,
                    variants = listOf(
                        SchemaRowVariantSpec(
                            id = "eq",
                            label = "Equals",
                            slotFields = listOf(StringFieldSpec("rhs", label = "RHS", defaultValue = "x", required = true))
                        ),
                        SchemaRowVariantSpec(
                            id = "gt",
                            label = "Greater",
                            slotFields = listOf(IntFieldSpec("num", label = "Num", defaultValue = 5))
                        )
                    )
                ),
                ObjectListFieldSpec(
                    key = "objItems",
                    label = "Object Items",
                    allowReordering = true,
                    allowDeletion = true,
                    itemSchema = ObjectSchema(
                        id = "wave5_obj_item",
                        nodes = listOf(
                            StringFieldSpec("title", label = "Title", defaultValue = "item", required = true),
                            SelectFieldSpec(
                                key = "refSel",
                                label = "Ref Select",
                                queryFilterRefs = mapOf("tag" to SchemaFilterValue.FieldRef(".tag")),
                                optionsProvider = { ctx ->
                                    listOf(SchemaOption("opt", ctx.parent?.getString("tag").orEmpty()))
                                }
                            )
                        )
                    )
                ),
                OrderedMultiSelectFieldSpec(
                    key = "multi",
                    label = "Ordered Multi",
                    staticOptions = listOf(
                        SchemaOption("one", "One"),
                        SchemaOption("two", "Two"),
                        SchemaOption("three", "Three")
                    ),
                    defaultValue = listOf("one")
                )
            )
        )

        val form = SchemaForm(schema = schema)

        // Separator controller methods
        val sepCtrl = form.findField("sep1") as SchemaSeparatorController
        expect(sepCtrl.validate(SchemaEvalContext())).toBe(true)
        sepCtrl.setValueAndSaved("ignored")
        sepCtrl.value = "ignored"
        sepCtrl.savedValue = "ignored"
        sepCtrl.applyConstraint(SchemaConstraintTarget.VISIBLE, false)
        expect(sepCtrl.isVisible).toBe(false)
        sepCtrl.applyConstraint(SchemaConstraintTarget.VISIBLE, true)

        // BaseFieldController constraints & validation when hidden
        val tagCtrl = form.findField("tag") as SchemaBaseFieldController
        tagCtrl.applyConstraint(SchemaConstraintTarget.LABEL, "Renamed Tag")
        tagCtrl.applyConstraint(SchemaConstraintTarget.DESCRIPTION, "Updated description")
        tagCtrl.applyConstraint(SchemaConstraintTarget.DEFAULT_VALUE, "v2")
        tagCtrl.resetToDefault()
        expect(tagCtrl.value).toEqual("v2")
        tagCtrl.value = ""
        expect(form.validate()).toBe(false)
        tagCtrl.applyConstraint(SchemaConstraintTarget.VISIBLE, false)
        expect(tagCtrl.validate(SchemaEvalContext())).toBe(true)
        tagCtrl.applyConstraint(SchemaConstraintTarget.VISIBLE, true)
        tagCtrl.value = "ok"

        // IndexedGroupController slot switching, setDataValue, setValueAndSaved, reset, constraints
        val slotsCtrl = form.findField("slots") as SchemaIndexedGroupController
        slotsCtrl.setValueAndSaved(listOf(mapOf("gain" to 3, "mode" to "a"), mapOf("gain" to 4, "mode" to "b")))
        expect(slotsCtrl.isChanged).toBe(false)
        slotsCtrl.value = listOf(mapOf("gain" to 8, "mode" to "b"), mapOf("gain" to 9, "mode" to "a"))
        expect(slotsCtrl.isChanged).toBe(true)
        slotsCtrl.selectSlot(1)
        slotsCtrl.reset()
        expect(slotsCtrl.isChanged).toBe(false)
        slotsCtrl.applyConstraint(SchemaConstraintTarget.VISIBLE, false)
        expect(slotsCtrl.isVisible).toBe(false)
        slotsCtrl.applyConstraint(SchemaConstraintTarget.VISIBLE, true)

        // AsyncGroupController pending + resolved + failed states
        val asyncPendingCtrl = form.findField("asyncPending") as SchemaAsyncGroupController
        asyncPendingCtrl.savedValue = mapOf("asyncField" to "saved")
        asyncPendingCtrl.setDataValue(mapOf("asyncField" to "pending"), markAsSaved = false)
        asyncPendingCtrl.applyConstraint(SchemaConstraintTarget.LABEL, "Pending Renamed")
        asyncPendingCtrl.applyConstraint(SchemaConstraintTarget.DESCRIPTION, "Pending Desc 2")
        asyncPendingCtrl.applyConstraint(SchemaConstraintTarget.VISIBLE, false)
        asyncPendingCtrl.applyConstraint(SchemaConstraintTarget.VISIBLE, true)
        asyncPendingCtrl.applyConstraint(SchemaConstraintTarget.ENABLED, false)
        asyncPendingCtrl.applyConstraint(SchemaConstraintTarget.ENABLED, true)

        pendingAccept?.invoke(
            listOf(StringFieldSpec("asyncField", label = "Async Field", defaultValue = "def"))
        )
        expect(asyncPendingCtrl.findNestedController("asyncField")?.value).toEqual("pending")
        asyncPendingCtrl.setValueAndSaved(mapOf("asyncField" to "committed"))
        expect(asyncPendingCtrl.isChanged).toBe(false)

        val asyncFailCtrl = form.findField("asyncFail") as SchemaAsyncGroupController
        expect(asyncFailCtrl.validate(SchemaEvalContext())).toBe(false)

        // PolymorphicRowListSchemaFieldController add, moveRowUp, moveRowDown, remove
        val polyCtrl = form.findField("polyRows") as PolymorphicRowListSchemaFieldController
        expect(polyCtrl.addRow("eq")).toBe(true)
        expect(polyCtrl.addRow("gt")).toBe(true)
        expect(polyCtrl.moveRowUp(0)).toBe(false)
        expect(polyCtrl.moveRowUp(1)).toBe(true)
        expect(polyCtrl.moveRowDown(0)).toBe(true)
        expect(polyCtrl.removeRowAt(0)).toBe(true)

        // ObjectListSchemaFieldController add, moveItemUp, moveItemDown, remove
        val objCtrl = form.findField("objItems") as ObjectListSchemaFieldController
        expect(objCtrl.addItem(mapOf("title" to "first"))).toBe(true)
        expect(objCtrl.addItem(mapOf("title" to "second"))).toBe(true)
        expect(objCtrl.moveItemUp(0)).toBe(false)
        expect(objCtrl.moveItemUp(1)).toBe(true)
        expect(objCtrl.moveItemDown(0)).toBe(true)
        expect(objCtrl.removeItemAt(0)).toBe(true)

        // OrderedMultiSelectSchemaFieldController picker + constraints
        val multiCtrl = form.findField("multi") as OrderedMultiSelectSchemaFieldController
        multiCtrl.pickerSelect.selectedValue = "two"
        multiCtrl.addButton.triggerClick()
        multiCtrl.applyConstraint(SchemaConstraintTarget.MAX, 3)
        multiCtrl.applyConstraint(SchemaConstraintTarget.OPTIONS, listOf(SchemaOption("three", "Three")))
        multiCtrl.pickerSelect.selectedValue = "three"
        multiCtrl.addButton.triggerClick()
        expect(SchemaValueCodec.coerceOrderedMultiSelectValue(multiCtrl.spec as OrderedMultiSelectFieldSpec, multiCtrl.value).size).toEqual(3)
    }
}
