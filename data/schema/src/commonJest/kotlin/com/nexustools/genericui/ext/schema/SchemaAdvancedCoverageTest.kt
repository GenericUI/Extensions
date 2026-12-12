package com.nexustools.genericui.ext.schema

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.ColorPicker
import com.nexustools.genericui.component.form.ComboBox
import com.nexustools.genericui.component.form.NumberField
import com.nexustools.genericui.component.form.PasswordField
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.form.Slider
import com.nexustools.genericui.component.form.Switch
import com.nexustools.genericui.component.form.TextArea
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.system.PreferenceStore
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.BooleanFieldSpec
import com.nexustools.knode.schema.ColorFieldSpec
import com.nexustools.knode.schema.CompoundNumberFieldSpec
import com.nexustools.knode.schema.CubicBezierFieldSpec
import com.nexustools.knode.schema.CustomFieldSpec
import com.nexustools.knode.schema.DoubleFieldSpec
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
import com.nexustools.knode.schema.SchemaFileFilter
import com.nexustools.knode.schema.SchemaFilterValue
import com.nexustools.knode.schema.SchemaGroupSpec
import com.nexustools.knode.schema.SchemaIndexedGroupSpec
import com.nexustools.knode.schema.SchemaJsonCodec
import com.nexustools.knode.schema.SchemaNode
import com.nexustools.knode.schema.SchemaOption
import com.nexustools.knode.schema.SchemaPreset
import com.nexustools.knode.schema.SchemaReactiveRule
import com.nexustools.knode.schema.SchemaRegistry
import com.nexustools.knode.schema.SchemaRowVariantSpec
import com.nexustools.knode.schema.SchemaSectionSpec
import com.nexustools.knode.schema.SchemaSeparatorSpec
import com.nexustools.knode.schema.SchemaValidator
import com.nexustools.knode.schema.SchemaValueCodec
import com.nexustools.knode.schema.SchemaWidgetHint
import com.nexustools.knode.schema.SelectFieldSpec
import com.nexustools.knode.schema.StringFieldSpec
import kotlin.math.abs

private data class AdvConfigModel(
    val host: String = "localhost",
    val port: Int = 8080
)

private data class UnregisteredAdvModel(val x: Int = 1)

private object AdvConfigDescriptor : SchemaDescriptor<AdvConfigModel> {
    override val schema: ObjectSchema = ObjectSchema(
        id = "adv_cfg_model",
        title = "Advanced Config",
        description = "Config description",
        presets = listOf(
            SchemaPreset("prod", "Production", values = mapOf("host" to "prod.example.com", "port" to 443))
        ),
        nodes = listOf(
            StringFieldSpec("host", "Host", defaultValue = "localhost", required = true),
            IntFieldSpec("port", "Port", defaultValue = 8080, min = 1, max = 65535)
        )
    )

    override fun defaultInstance(): AdvConfigModel = AdvConfigModel()
    override fun toValueMap(instance: AdvConfigModel): Map<String, Any?> = linkedMapOf(
        "host" to instance.host,
        "port" to instance.port
    )
    override fun fromValueMap(values: Map<String, Any?>): AdvConfigModel = AdvConfigModel(
        host = values["host"]?.toString() ?: "localhost",
        port = (values["port"] as? Number)?.toInt() ?: 8080
    )
    override fun toBinaryValue(instance: AdvConfigModel): BinaryValue =
        SchemaBinaryCodec.toBinaryValue(schema, toValueMap(instance))
    override fun fromBinaryValue(value: BinaryValue): AdvConfigModel =
        fromValueMap(SchemaBinaryCodec.fromBinaryValue(schema, value))
    override fun toJson(instance: AdvConfigModel): String =
        SchemaJsonCodec.encodeValues(schema, toValueMap(instance))
    override fun fromJson(json: String): AdvConfigModel =
        fromValueMap(SchemaJsonCodec.decodeValues(schema, json))
}

private fun gatherTree(root: AbstractComponent): List<AbstractComponent> {
    val out = mutableListOf(root)
    if (root is AbstractContainer) {
        for (child in root.children) {
            out.addAll(gatherTree(child))
        }
    }
    return out
}

@JestSuite
val schemaAdvancedCoverageSuite: JestSuiteNode = jestSuite("SchemaAdvancedCoverageTest") {

    it("covers String, Boolean, Int, Double, Color, CompoundNumber, and CubicBezier UI paths and constraints") {
        var previewCallback: ((List<Float>) -> Unit)? = null
        val schema = ObjectSchema(
            id = "scalar_ui_cov",
            title = "Scalars",
            nodes = listOf(
                StringFieldSpec(
                    key = "secretKey",
                    label = "Secret",
                    defaultValue = "abc",
                    maxLength = 5,
                    widgetHint = SchemaWidgetHint.SECRET
                ),
                StringFieldSpec(
                    key = "notes",
                    label = "Notes",
                    defaultValue = "line1",
                    maxLength = 8,
                    rows = 4,
                    widgetHint = SchemaWidgetHint.MULTILINE
                ),
                StringFieldSpec(
                    key = "hostSuggest",
                    label = "Host",
                    defaultValue = "custom-host",
                    maxLength = 6,
                    suggestions = listOf("localhost", "127.0.0.1"),
                    suggestionsProvider = { ctx ->
                        if (ctx.getString("secretKey") == "ext") listOf("ext.local", "backup.local")
                        else listOf("localhost", "127.0.0.1")
                    }
                ),
                StringFieldSpec(
                    key = "filePath",
                    label = "File",
                    defaultValue = "/tmp/a.txt",
                    widgetHint = SchemaWidgetHint.FILE_PATH,
                    fileFilters = listOf(SchemaFileFilter("Text", listOf("txt")))
                ),
                StringFieldSpec(
                    key = "folderPath",
                    label = "Folder",
                    defaultValue = "/tmp",
                    widgetHint = SchemaWidgetHint.FOLDER_PATH
                ),
                BooleanFieldSpec("chk", "Checkbox", defaultValue = false, widgetHint = SchemaWidgetHint.CHECKBOX),
                BooleanFieldSpec("sw", "Switch", defaultValue = true, widgetHint = SchemaWidgetHint.SWITCH),
                BooleanFieldSpec("sel01", "ZeroOne", defaultValue = false, widgetHint = SchemaWidgetHint.SELECT_ZERO_ONE),
                IntFieldSpec(
                    key = "stepperInt",
                    label = "Stepper Int",
                    defaultValue = 10,
                    min = 0,
                    max = 20,
                    step = 2,
                    unit = "ms",
                    widgetHint = SchemaWidgetHint.STEPPER,
                    quickChips = listOf(4, 12)
                ),
                IntFieldSpec(
                    key = "sliderLong",
                    label = "Slider Long",
                    defaultValue = 5,
                    min = 0,
                    max = 10,
                    isLong = true,
                    widgetHint = SchemaWidgetHint.SLIDER_WITH_FIELD
                ),
                DoubleFieldSpec(
                    key = "stepperDbl",
                    label = "Stepper Double",
                    defaultValue = 1.5,
                    min = 0.0,
                    max = 5.0,
                    step = 0.5,
                    precision = 2,
                    unit = "s",
                    widgetHint = SchemaWidgetHint.STEPPER,
                    quickChips = listOf(2.0, 3.5)
                ),
                DoubleFieldSpec(
                    key = "sliderFloat",
                    label = "Slider Float",
                    defaultValue = 0.5,
                    min = 0.0,
                    max = 1.0,
                    step = 0.1,
                    isFloat = true,
                    widgetHint = SchemaWidgetHint.SLIDER_WITH_FIELD
                ),
                ColorFieldSpec(
                    key = "alphaColor",
                    label = "Alpha Color",
                    defaultValue = "#11223380",
                    allowAlpha = true,
                    returnExternalColorValue = true,
                    quickChips = listOf("#FF0000", "#00FF0080")
                ),
                CompoundNumberFieldSpec(
                    key = "tupleNum",
                    label = "Tuple",
                    unitLabels = listOf("W", ""),
                    radices = listOf(1.0, 1.0),
                    slotSteps = listOf(0.5, 0.25),
                    tupleMode = true,
                    defaultValue = listOf(2.0, 3.0)
                ),
                CompoundNumberFieldSpec(
                    key = "scalarCompound",
                    label = "Scalar Compound",
                    unitLabels = listOf("m", "cm"),
                    radices = listOf(100.0, 1.0),
                    min = 0.0,
                    max = 500.0,
                    defaultValue = 150.0
                ),
                CubicBezierFieldSpec(
                    key = "curve",
                    label = "Curve",
                    defaultValue = listOf(0.25f, 0.1f, 0.25f, 1.0f)
                )
            )
        )

        val form = SchemaForm(
            schema = schema,
            bezierPreviewFactories = mapOf(
                "curve" to { _, onUpdate ->
                    previewCallback = onUpdate
                    Label("Preview")
                }
            )
        )

        // StringFieldController variants
        val secretCtrl = form.findField("secretKey") as StringSchemaFieldController
        val pw = gatherTree(secretCtrl.rootComponent).filterIsInstance<PasswordField>().single()
        pw.onValueChanged?.invoke("toolongpassword")
        expect(secretCtrl.value).toBe("toolo")
        secretCtrl.applyConstraint(SchemaConstraintTarget.PLACEHOLDER, "Enter secret")
        expect(pw.placeholder).toBe("Enter secret")
        secretCtrl.value = null
        expect(secretCtrl.value).toBe("")
        secretCtrl.isEnabled = false
        expect(pw.isEnabled).toBe(false)
        secretCtrl.isEnabled = true

        val notesCtrl = form.findField("notes") as StringSchemaFieldController
        val area = gatherTree(notesCtrl.rootComponent).filterIsInstance<TextArea>().single()
        area.onValueChanged?.invoke("1234567890")
        expect(notesCtrl.value).toBe("12345678")

        val suggestCtrl = form.findField("hostSuggest") as StringSchemaFieldController
        val combo = gatherTree(suggestCtrl.rootComponent).filterIsInstance<ComboBox>().single()
        combo.onSelectionChanged?.invoke("123456789")
        expect(suggestCtrl.value).toBe("123456")
        secretCtrl.value = "ext"
        suggestCtrl.refreshOptions(SchemaEvalContext(mapOf("secretKey" to "ext")))
        suggestCtrl.applyConstraint(
            SchemaConstraintTarget.OPTIONS,
            listOf(SchemaOption("opt1", "Option 1"), "opt2")
        )
        expect(combo.options.any { it.value == "opt1" }).toBe(true)
        expect(combo.options.any { it.value == "opt2" }).toBe(true)
        suggestCtrl.isEnabled = false
        expect(combo.isEnabled).toBe(false)

        val fileCtrl = form.findField("filePath") as StringSchemaFieldController
        val fileBtn = gatherTree(fileCtrl.rootComponent).filterIsInstance<Button>().single()
        fileCtrl.isEnabled = false
        expect(fileBtn.isEnabled).toBe(false)
        fileCtrl.isEnabled = true
        expect(fileBtn.isEnabled).toBe(true)

        // BooleanFieldController UI callbacks
        val chkCtrl = form.findField("chk") as BooleanSchemaFieldController
        val chk = gatherTree(chkCtrl.rootComponent).filterIsInstance<CheckBox>().single()
        chk.onCheckedChanged?.invoke(true)
        expect(chkCtrl.value).toBe(true)
        chkCtrl.value = null
        expect(chkCtrl.value).toBe(false)
        chkCtrl.isEnabled = false
        expect(chk.isEnabled).toBe(false)

        val swCtrl = form.findField("sw") as BooleanSchemaFieldController
        val sw = gatherTree(swCtrl.rootComponent).filterIsInstance<Switch>().single()
        sw.onCheckedChanged?.invoke(false)
        expect(swCtrl.value).toBe(false)

        val sel01Ctrl = form.findField("sel01") as BooleanSchemaFieldController
        val sel01 = gatherTree(sel01Ctrl.rootComponent).filterIsInstance<Select>().single()
        sel01.onSelectionChanged?.invoke("1")
        expect(sel01Ctrl.value).toBe(true)

        // IntSchemaFieldController stepper, chips, slider, constraints, isLong
        val sIntCtrl = form.findField("stepperInt") as IntSchemaFieldController
        val sIntButtons = gatherTree(sIntCtrl.rootComponent).filterIsInstance<Button>()
        val intMinus = sIntButtons.first { it.text == "-" }
        val intPlus = sIntButtons.first { it.text == "+" }
        val intChip4 = sIntButtons.first { it.text == "4" }
        intPlus.triggerClick()
        expect(sIntCtrl.value).toBe(12)
        intMinus.triggerClick()
        expect(sIntCtrl.value).toBe(10)
        intChip4.triggerClick()
        expect(sIntCtrl.value).toBe(4)
        val intNf = gatherTree(sIntCtrl.rootComponent).filterIsInstance<NumberField>().single()
        intNf.onValueChanged?.invoke("16")
        expect(sIntCtrl.value).toBe(16)
        intNf.onValueChanged?.invoke("not-a-num")
        expect(sIntCtrl.value).toBe(16)
        sIntCtrl.applyConstraint(SchemaConstraintTarget.MIN, "8")
        sIntCtrl.applyConstraint(SchemaConstraintTarget.MAX, 14)
        expect(sIntCtrl.value).toBe(14)
        sIntCtrl.applyConstraint(SchemaConstraintTarget.STEP, "3")
        sIntCtrl.applyConstraint(SchemaConstraintTarget.PLACEHOLDER, "ignored")
        sIntCtrl.isEnabled = false
        expect(intMinus.isEnabled).toBe(false)
        expect(intPlus.isEnabled).toBe(false)
        expect(intChip4.isEnabled).toBe(false)
        sIntCtrl.setValueAndSaved(10)
        expect(sIntCtrl.savedValue).toBe(10)

        val lCtrl = form.findField("sliderLong") as IntSchemaFieldController
        val lSlider = gatherTree(lCtrl.rootComponent).filterIsInstance<Slider>().single()
        lSlider.onValueChanged?.invoke(7.0)
        expect(lCtrl.value).toBe(7L)
        lCtrl.isEnabled = false
        expect(lSlider.isEnabled).toBe(false)

        // DoubleSchemaFieldController stepper, chips, slider, constraints, isFloat
        val sDblCtrl = form.findField("stepperDbl") as DoubleSchemaFieldController
        val sDblButtons = gatherTree(sDblCtrl.rootComponent).filterIsInstance<Button>()
        sDblButtons.first { it.text == "+" }.triggerClick()
        expect(abs((sDblCtrl.value as Double) - 2.0) < 1e-6).toBe(true)
        sDblButtons.first { it.text == "-" }.triggerClick()
        expect(abs((sDblCtrl.value as Double) - 1.5) < 1e-6).toBe(true)
        sDblButtons.first { it.text == "3.50" }.triggerClick()
        expect(abs((sDblCtrl.value as Double) - 3.5) < 1e-6).toBe(true)
        val dblNf = gatherTree(sDblCtrl.rootComponent).filterIsInstance<NumberField>().single()
        dblNf.onValueChanged?.invoke("2.25")
        expect(abs((sDblCtrl.value as Double) - 2.25) < 1e-6).toBe(true)
        dblNf.onValueChanged?.invoke("NaN")
        sDblCtrl.applyConstraint(SchemaConstraintTarget.MIN, "1.0")
        sDblCtrl.applyConstraint(SchemaConstraintTarget.MAX, 3.0)
        sDblCtrl.applyConstraint(SchemaConstraintTarget.STEP, "0.25")
        sDblCtrl.applyConstraint(SchemaConstraintTarget.STEP, -1.0)
        sDblCtrl.applyConstraint(SchemaConstraintTarget.LABEL, "ignored")
        expect(sDblCtrl.stringValue).toBe("2.25")
        sDblCtrl.setValueAndSaved(1.25)
        expect(abs((sDblCtrl.savedValue as Double) - 1.25) < 1e-6).toBe(true)
        sDblCtrl.isEnabled = false
        expect(sDblButtons.first { it.text == "+" }.isEnabled).toBe(false)

        val fCtrl = form.findField("sliderFloat") as DoubleSchemaFieldController
        val fSlider = gatherTree(fCtrl.rootComponent).filterIsInstance<Slider>().single()
        fSlider.onValueChanged?.invoke(0.8)
        expect(fCtrl.value is Float).toBe(true)
        expect(abs((fCtrl.value as Float) - 0.8f) < 1e-5f).toBe(true)
        fCtrl.setValueAndSaved(0.4f)
        expect(fCtrl.savedValue is Float).toBe(true)
        fCtrl.isEnabled = false
        expect(fSlider.isEnabled).toBe(false)

        // ColorSchemaFieldController with allowAlpha + returnExternalColorValue + quickChips
        val colorCtrl = form.findField("alphaColor") as ColorSchemaFieldController
        expect(colorCtrl.value is RgbaColor).toBe(true)
        val picker = gatherTree(colorCtrl.rootComponent).filterIsInstance<ColorPicker>().single()
        val hexTf = gatherTree(colorCtrl.rootComponent).filterIsInstance<TextField>().first { it !is ColorPicker }
        val redChip = gatherTree(colorCtrl.rootComponent).filterIsInstance<Button>().first { it.text == "#FF0000" }
        redChip.triggerClick()
        expect(colorCtrl.value).toEqual(RgbaColor(255, 0, 0, 255))
        picker.onColorChanged?.invoke(RgbaColor(10, 20, 30, 128))
        expect(colorCtrl.value).toEqual(RgbaColor(10, 20, 30, 128))
        hexTf.onValueChanged?.invoke("#010203")
        expect(colorCtrl.value).toEqual(RgbaColor(1, 2, 3, 255))
        hexTf.onValueChanged?.invoke("invalid-css")
        colorCtrl.value = null
        expect(colorCtrl.value).toEqual(RgbaColor.fromHex("#11223380"))
        colorCtrl.value = Any()
        expect(colorCtrl.stringValue.startsWith("#")).toBe(true)
        colorCtrl.isEnabled = false
        expect(picker.isEnabled).toBe(false)
        expect(hexTf.isEnabled).toBe(false)
        expect(redChip.isEnabled).toBe(false)

        // CompoundNumberSchemaFieldController tupleMode & scalar bounds
        val tupleCtrl = form.findField("tupleNum") as CompoundNumberSchemaFieldController
        val tupleNfs = gatherTree(tupleCtrl.rootComponent).filterIsInstance<NumberField>()
        tupleNfs[0].value = "4.5"
        tupleNfs[0].onValueChanged?.invoke("4.5")
        @Suppress("UNCHECKED_CAST")
        val tupleVal = tupleCtrl.value as List<Double>
        expect(abs(tupleVal[0] - 4.5) < 1e-6).toBe(true)
        tupleCtrl.isEnabled = false
        expect(tupleNfs[0].isEnabled).toBe(false)

        val scCtrl = form.findField("scalarCompound") as CompoundNumberSchemaFieldController
        val scNfs = gatherTree(scCtrl.rootComponent).filterIsInstance<NumberField>()
        scNfs[0].value = "2"
        scNfs[0].onValueChanged?.invoke("2")
        scCtrl.applyConstraint(SchemaConstraintTarget.MIN, "50")
        scCtrl.applyConstraint(SchemaConstraintTarget.MAX, 180.0)
        scCtrl.applyConstraint(SchemaConstraintTarget.STEP, 1.0)
        scCtrl.value = 999.0
        expect(abs((scCtrl.value as Double) - 180.0) < 1e-6).toBe(true)

        // CubicBezierSchemaFieldController preview + field edits + enabled state
        val curveCtrl = form.findField("curve") as CubicBezierSchemaFieldController
        val curveNfs = gatherTree(curveCtrl.rootComponent).filterIsInstance<NumberField>()
        curveNfs[0].onValueChanged?.invoke("2.0") // clamps X1 to 1.0
        curveNfs[1].onValueChanged?.invoke("-0.5") // Y1 stays -0.5
        curveNfs[2].onValueChanged?.invoke("invalid")
        @Suppress("UNCHECKED_CAST")
        val cVals = curveCtrl.value as List<Float>
        expect(cVals[0]).toBe(1.0f)
        expect(cVals[1]).toBe(-0.5f)
        previewCallback?.invoke(listOf(0.1f, 0.2f, 0.9f, 0.8f))
        expect(curveCtrl.value).toEqual(listOf(0.1f, 0.2f, 0.9f, 0.8f))
        curveCtrl.isEnabled = false
        expect(curveNfs[0].isEnabled).toBe(false)
    }

    it("covers Select, OrderedMultiSelect, PolymorphicRowList, and ObjectList full controller lifecycles") {
        var failSelectAsync = false
        var multiAsyncCb: ((List<SchemaOption>) -> Unit)? = null
        var multiAsyncErr: ((Throwable) -> Unit)? = null

        val schema = ObjectSchema(
            id = "collections_cov",
            title = "Collections",
            nodes = listOf(
                StringFieldSpec("region", "Region", defaultValue = ""),
                SelectFieldSpec(
                    key = "server",
                    label = "Server",
                    defaultValue = null,
                    prependNullOption = SchemaOption("", "(Auto)"),
                    queryFilterRefs = mapOf("region" to SchemaFilterValue.FieldRef("region", required = true)),
                    asyncOptionsLoader = { _, _ ->
                        if (failSelectAsync) {
                            SchemaAsyncResult.failed(IllegalStateException("Server list down"))
                        } else {
                            SchemaAsyncResult.async { ok, _ -> ok(listOf(SchemaOption("s1", "Server 1"))) }
                        }
                    }
                ),
                OrderedMultiSelectFieldSpec(
                    key = "steps",
                    label = "Steps",
                    searchable = true,
                    required = true,
                    maxItems = 2,
                    allowDuplicates = false,
                    allowDeletion = true,
                    serializeAsJsonString = true,
                    queryFilterRefs = mapOf("region" to SchemaFilterValue.FieldRef("region", required = true)),
                    asyncOptionsLoader = { _, _ ->
                        SchemaAsyncResult.async { ok, err ->
                            multiAsyncCb = ok
                            multiAsyncErr = err
                        }
                    }
                ),
                PolymorphicRowListFieldSpec(
                    key = "rules",
                    label = "Rules",
                    required = true,
                    maxRows = 2,
                    allowReordering = true,
                    allowDeletion = true,
                    serializeAsJsonString = true,
                    variants = listOf(
                        SchemaRowVariantSpec(
                            id = "eq",
                            label = "Equals",
                            slotFields = listOf(
                                StringFieldSpec("rhs", "RHS", required = true),
                                SelectFieldSpec("op", "Op", defaultValue = "a", optionsProvider = {
                                    listOf(SchemaOption("a", "A"), SchemaOption("b", "B"))
                                })
                            )
                        ),
                        SchemaRowVariantSpec(
                            id = "gt",
                            label = "Greater",
                            slotFields = listOf(IntFieldSpec("num", "Num", defaultValue = 1))
                        )
                    )
                ),
                ObjectListFieldSpec(
                    key = "items",
                    label = "Items",
                    required = true,
                    maxItems = 2,
                    allowReordering = true,
                    allowDeletion = true,
                    serializeAsJsonString = true,
                    itemSchema = ObjectSchema(
                        id = "obj_item",
                        nodes = listOf(
                            StringFieldSpec("name", "Name", defaultValue = "init", required = true),
                            SelectFieldSpec("kind", "Kind", defaultValue = "k1", optionsProvider = {
                                listOf(SchemaOption("k1", "K1"))
                            })
                        )
                    )
                )
            )
        )

        val form = SchemaForm(schema)
        val srvCtrl = form.findField("server") as SelectSchemaFieldController
        val multiCtrl = form.findField("steps") as OrderedMultiSelectSchemaFieldController
        val polyCtrl = form.findField("rules") as PolymorphicRowListSchemaFieldController
        val listCtrl = form.findField("items") as ObjectListSchemaFieldController

        // Trigger async failure on Select
        failSelectAsync = true
        form.findField("region")!!.value = "us-east"
        expect(srvCtrl.errorLabel.isVisible).toBe(true)

        // Trigger async success on Select and constraints
        failSelectAsync = false
        srvCtrl.refreshOptions(SchemaEvalContext(mapOf("region" to "us-east")))
        srvCtrl.selectWidget.onSelectionChanged?.invoke("s1")
        expect(srvCtrl.value).toBe("s1")
        srvCtrl.applyConstraint(SchemaConstraintTarget.OPTIONS, listOf(SelectOption("s2", "Server 2")))
        srvCtrl.applyConstraint(SchemaConstraintTarget.QUERY_FILTER, mapOf("region" to "eu"))
        srvCtrl.applyConstraint(SchemaConstraintTarget.LABEL, "Node")
        srvCtrl.applyConstraint(SchemaConstraintTarget.MAX, 10)
        srvCtrl.isEnabled = false
        expect(srvCtrl.selectWidget.isEnabled).toBe(false)
        srvCtrl.isEnabled = true

        // OrderedMultiSelect async failure then success + UI buttons + constraints
        multiAsyncErr?.invoke(IllegalStateException("Multi load failed"))
        expect(multiCtrl.errorLabel.isVisible).toBe(true)
        multiCtrl.refreshOptions(SchemaEvalContext(mapOf("region" to "us-east")))
        multiAsyncCb?.invoke(listOf(SchemaOption("a", "Alpha"), SchemaOption("b", "Beta"), SchemaOption("c", "Gamma")))
        expect(multiCtrl.errorLabel.isVisible).toBe(false)

        // Required validation fails when empty
        expect(multiCtrl.validate(SchemaEvalContext())).toBe(false)
        multiCtrl.pickerSelect.selectedValue = "a"
        multiCtrl.addButton.triggerClick()
        multiCtrl.pickerSelect.selectedValue = "b"
        multiCtrl.addButton.triggerClick()
        expect(multiCtrl.addItem("c")).toBe(false) // at maxItems = 2

        val rowButtons = gatherTree(multiCtrl.itemsContainer).filterIsInstance<Button>()
        rowButtons.first { it.text == "⮟" }.triggerClick() // moveItemDown(0)
        expect(multiCtrl.value.toString()).toBe("[\"b\",\"a\"]")
        val rowButtons2 = gatherTree(multiCtrl.itemsContainer).filterIsInstance<Button>()
        rowButtons2.first { it.text == "X" }.triggerClick() // removeItemAt(0)
        expect(multiCtrl.value.toString()).toBe("[\"a\"]")

        multiCtrl.applyConstraint(SchemaConstraintTarget.MAX, null)
        multiCtrl.applyConstraint(SchemaConstraintTarget.ITEM_SEPARATOR, { idx: Int -> if (idx == 1) "First" else null })
        multiCtrl.applyConstraint(SchemaConstraintTarget.OPTIONS, listOf("x", "y"))
        multiCtrl.applyConstraint(SchemaConstraintTarget.QUERY_FILTER, mapOf("region" to "eu"))
        multiCtrl.applyConstraint(SchemaConstraintTarget.MIN, 0)
        multiCtrl.value = listOf("x", "y")
        expect(multiCtrl.validate(SchemaEvalContext())).toBe(true)
        multiCtrl.isEnabled = false
        expect(multiCtrl.addButton.isEnabled).toBe(false)
        multiCtrl.isEnabled = true

        // PolymorphicRowList UI buttons + editing nested slots + validation + enabled
        expect(polyCtrl.validate(SchemaEvalContext())).toBe(false) // required
        polyCtrl.addButton.triggerClick()
        polyCtrl.addRow("gt")
        expect(polyCtrl.addRow("eq")).toBe(false) // maxRows = 2
        val polyButtons = gatherTree(polyCtrl.rowsContainer).filterIsInstance<Button>()
        polyButtons.first { it.text == "⮟" }.triggerClick()
        expect(polyCtrl.moveRowUp(0)).toBe(false)
        expect(polyCtrl.moveRowDown(1)).toBe(false)
        polyCtrl.refreshOptions(SchemaEvalContext())
        // First row is now "gt", second row is "eq" with empty required "rhs"
        expect(polyCtrl.validate(SchemaEvalContext())).toBe(false)
        val slotTextFields = gatherTree(polyCtrl.rowsContainer).filterIsInstance<TextField>()
        slotTextFields.first().onValueChanged?.invoke("ok-rhs")
        polyCtrl.isEnabled = false
        expect(polyCtrl.addButton.isEnabled).toBe(false)
        polyCtrl.isEnabled = true
        gatherTree(polyCtrl.rowsContainer).filterIsInstance<Button>().first { it.text == "X" }.triggerClick()
        polyCtrl.value = "[]"
        expect(polyCtrl.rowsContainer.children.isEmpty()).toBe(true)

        // ObjectList UI buttons + nested validation + save/reset + findNestedController
        expect(listCtrl.validate(SchemaEvalContext())).toBe(false) // required
        listCtrl.addButton.triggerClick()
        listCtrl.addItem(mapOf("name" to "second"))
        expect(listCtrl.addItem()).toBe(false) // maxItems = 2
        expect(listCtrl.findNestedController("[0].name")).toBeNotNull()
        expect(listCtrl.findNestedController("badpath")).toBeNull()
        val listBtns = gatherTree(listCtrl.listContainer).filterIsInstance<Button>()
        listBtns.first { it.text == "⮟" }.triggerClick()
        expect((listCtrl.value as String).contains("second")).toBe(true)
        listCtrl.save()
        listCtrl.reset()
        listCtrl.refreshOptions(SchemaEvalContext())
        listCtrl.reconcileNestedContext(SchemaEvalContext())
        // Clear required name in item 0 to trigger nested validation error
        listCtrl.findNestedController("[0].name")!!.value = ""
        expect(listCtrl.validate(SchemaEvalContext())).toBe(false)
        listCtrl.findNestedController("[0].name")!!.value = "fixed"
        expect(listCtrl.validate(SchemaEvalContext())).toBe(true)
        listCtrl.isEnabled = false
        expect(listCtrl.addButton.isEnabled).toBe(false)
        listCtrl.isEnabled = true
        gatherTree(listCtrl.listContainer).filterIsInstance<Button>().first { it.text == "X" }.triggerClick()
        listCtrl.value = "[]"
        expect(listCtrl.listContainer.children.isEmpty()).toBe(true)
    }

    it("covers SchemaModal, SchemaExtension, SchemaUiRendererRegistry, SchemaPreferenceCodec, and SchemaForm layouts/rules") {
        SchemaUiRendererRegistry.clear()
        SchemaRegistry.register(AdvConfigDescriptor)
        try {
            // SchemaUiRendererRegistry register/get/unregister
            val dummyRenderer = object : SchemaCustomFieldRenderer {
                override val rendererId: String = "adv-custom"
                override fun createFieldController(
                    spec: CustomFieldSpec,
                    initialContext: SchemaEvalContext,
                    labelText: String,
                    hostForm: SchemaForm
                ): SchemaFieldController = StringSchemaFieldController(
                    StringFieldSpec(spec.key, spec.label, defaultValue = "v"),
                    labelText,
                    false
                )
            }
            SchemaUiRendererRegistry.registerCustomRenderer(dummyRenderer)
            expect(SchemaUiRendererRegistry.getCustomRenderer("adv-custom")).toBe(dummyRenderer)
            SchemaUiRendererRegistry.unregisterCustomRenderer("adv-custom")
            expect(SchemaUiRendererRegistry.getCustomRenderer("adv-custom")).toBeNull()

            val bezierFactory: (List<Float>, (List<Float>) -> Unit) -> AbstractComponent = { _, _ -> Label("B") }
            SchemaUiRendererRegistry.registerBezierPreviewFactory("s1", "b1", bezierFactory)
            expect(SchemaUiRendererRegistry.getBezierPreviewFactory("s1", "b1")).toBeNotNull()
            SchemaUiRendererRegistry.unregisterBezierPreviewFactory("s1", "b1")
            expect(SchemaUiRendererRegistry.getBezierPreviewFactory("s1", "b1")).toBeNull()

            var groupMountedCount = 0
            SchemaUiRendererRegistry.registerGroupOnMounted("s1", "g1") { groupMountedCount++ }
            expect(SchemaUiRendererRegistry.getGroupOnMounted("s1", "g1")).toBeNotNull()
            SchemaUiRendererRegistry.unregisterGroupOnMounted("s1", "g1")
            expect(SchemaUiRendererRegistry.getGroupOnMounted("s1", "g1")).toBeNull()

            // SchemaExtension createForm & createModal overloads
            val reifiedForm = SchemaExtension.createForm<AdvConfigModel>(AdvConfigModel("api.test", 9000))
            expect(reifiedForm.toDataClass<AdvConfigModel>()).toEqual(AdvConfigModel("api.test", 9000))

            var unregisteredFormThrew = false
            try {
                SchemaExtension.createForm<UnregisteredAdvModel>()
            } catch (_: IllegalStateException) {
                unregisteredFormThrew = true
            }
            expect(unregisteredFormThrew).toBe(true)

            var modalApplied: AdvConfigModel? = null
            var modalCancelled = false
            val reifiedModal = SchemaExtension.createModal<AdvConfigModel>(
                initialInstance = AdvConfigModel("init.host", 80),
                headerSlot = Label("Header"),
                previewSlot = Label("Preview"),
                onApply = { modalApplied = it },
                onCancel = { modalCancelled = true }
            )
            expect(reifiedModal.selectPreset("prod")).toBe(true)
            expect(reifiedModal.selectPreset("missing")).toBe(false)
            reifiedModal.resetDefaultsButton?.triggerClick()
            expect(reifiedModal.form.getData()["port"]).toBe(8080)
            // Invalid host triggers error banner on apply
            reifiedModal.form.findField("host")!!.value = ""
            reifiedModal.applyButton.triggerClick()
            expect(reifiedModal.form.bannerAlert.isVisible).toBe(true)
            reifiedModal.form.findField("host")!!.value = "ok.host"
            reifiedModal.applyButton.triggerClick()
            expect(modalApplied).toEqual(AdvConfigModel("ok.host", 8080))
            reifiedModal.cancelButton.triggerClick()
            expect(modalCancelled).toBe(true)

            // Raw schema createModal with showPresetSelector=false, showResetDefaultsButton=false, blank title
            val rawModal = SchemaExtension.createModal(
                schema = ObjectSchema(id = "blank_title_id", title = "", nodes = listOf(StringFieldSpec("a", defaultValue = "x"))),
                showPresetSelector = false,
                showResetDefaultsButton = false,
                validateOnApply = false,
                closeOnApply = false
            )
            expect(rawModal.presetSelect).toBeNull()
            expect(rawModal.resetDefaultsButton).toBeNull()
            expect(rawModal.title).toBe("blank_title_id")
            rawModal.applyButton.triggerClick()

            // SchemaExtension color converter check
            val converter = SchemaValueCodec.externalColorConverter()!!
            expect(converter.canConvert(RgbaColor(1, 2, 3, 4))).toBe(true)
            expect(converter.canConvert("not-color")).toBe(false)
            expect(converter.toRgbaComponents("not-color")).toBeNull()
            expect(converter.fromRgbaComponents(10, 20, 30, 40)).toEqual(RgbaColor(10, 20, 30, 40))

            // SchemaForm COMPACT_INLINE, TABBED (no sections & unsectioned+sections), RESPONSIVE_GRID, groups, async/indexed/separator
            var asyncCallback: ((List<SchemaNode>) -> Unit)? = null
            var customHandlerCalls = 0
            val complexSchema = ObjectSchema(
                id = "complex_form",
                title = "Complex",
                description = "Detailed form",
                sections = listOf(SchemaSectionSpec("sec1", "Section 1", description = "Sec 1 desc")),
                nodes = listOf(
                    StringFieldSpec("unsec", "Unsectioned", defaultValue = "u", colSpan = 6),
                    BooleanFieldSpec("flag", "Flag", defaultValue = true, sectionId = "sec1"),
                    SchemaSeparatorSpec("sep", "Sep", description = "Sep desc", showLine = false, sectionId = "sec1"),
                    SchemaGroupSpec(
                        key = "grp",
                        label = "Group",
                        description = "Grp desc",
                        collapsible = false,
                        bordered = false,
                        children = listOf(StringFieldSpec("sub", "Sub", defaultValue = "s1"))
                    ),
                    SchemaIndexedGroupSpec(
                        key = "idxGrp",
                        label = "Indexed",
                        description = "Idx desc",
                        count = 2,
                        bordered = true,
                        serializeAsJsonString = true,
                        children = listOf(IntFieldSpec("val", "Val", defaultValue = 1, min = 0))
                    ),
                    SchemaAsyncGroupSpec(
                        key = "asyncPending",
                        label = "Async Pending",
                        description = "Async desc",
                        bordered = true,
                        loader = { SchemaAsyncResult.async { ok, _ -> asyncCallback = ok } }
                    ),
                    SchemaAsyncGroupSpec(
                        key = "asyncThrow",
                        label = "Async Throw",
                        collapsible = false,
                        bordered = false,
                        loader = { throw IllegalStateException("Sync throw") }
                    )
                ),
                reactiveRules = listOf(
                    SchemaReactiveRule(
                        targetPath = "sep",
                        targetConstraint = SchemaConstraintTarget.CUSTOM,
                        sourcePaths = emptyList(),
                        customKey = "k",
                        syncEvaluator = { "v" }
                    ),
                    SchemaReactiveRule(
                        targetPath = "unsec",
                        targetConstraint = SchemaConstraintTarget.DESCRIPTION,
                        sourcePaths = listOf("flag"),
                        asyncEvaluator = { SchemaAsyncResult.failed(IllegalStateException("ignore")) }
                    )
                )
            )

            val tabbed = SchemaForm(complexSchema, layoutMode = SchemaLayoutMode.TABBED, showHeader = true)
            expect(tabbed.tabContainer!!.entries.size).toBe(2) // General + sec1

            val tabbedNoSec = SchemaForm(
                ObjectSchema(id = "nosec", title = "", nodes = listOf(StringFieldSpec("x", defaultValue = "1"))),
                layoutMode = SchemaLayoutMode.TABBED
            )
            expect(tabbedNoSec.tabContainer!!.entries.size).toBe(1)

            val inlineForm = SchemaForm(complexSchema, layoutMode = SchemaLayoutMode.COMPACT_INLINE)
            inlineForm.customConstraintHandler = { _, _, _ -> customHandlerCalls++ }
            val formChangeEvents = mutableListOf<String>()
            val changeDisp = inlineForm.onChange { k, _ -> formChangeEvents.add(k) }

            // Test SchemaAsyncGroupController pending operations before async resolution
            val asyncCtrl = inlineForm.findField("asyncPending") as SchemaAsyncGroupController
            asyncCtrl.value = mapOf("dyn" to "queued")
            expect(asyncCtrl.isChanged).toBe(true)
            asyncCtrl.save()
            expect(asyncCtrl.isChanged).toBe(false)
            asyncCtrl.value = mapOf("dyn" to "edited")
            asyncCtrl.reset()
            expect((asyncCtrl.value as Map<*, *>)["dyn"]).toBe("queued")
            asyncCtrl.resetToDefault()
            expect(asyncCtrl.getModifiedDataValue().first).toBe(false)
            expect(asyncCtrl.getModifiedStringDataValue().first).toBe(false)
            asyncCtrl.applyConstraint(SchemaConstraintTarget.LABEL, "New Async")
            asyncCtrl.applyConstraint(SchemaConstraintTarget.DESCRIPTION, "New Desc")
            asyncCtrl.applyConstraint(SchemaConstraintTarget.VISIBLE, false)
            expect(asyncCtrl.validate(SchemaEvalContext())).toBe(true)
            asyncCtrl.applyConstraint(SchemaConstraintTarget.VISIBLE, true)
            val asyncDisp = asyncCtrl.onChange {}
            asyncDisp.dispose()
            asyncCallback?.invoke(listOf(StringFieldSpec("dyn", "Dyn", defaultValue = "d", required = true)))
            expect(inlineForm.findField("asyncPending.dyn")).toBeNotNull()
            asyncCtrl.findNestedController("dyn")?.value = "changed-dyn"
            expect(asyncCtrl.getModifiedDataValue().first).toBe(true)
            expect(asyncCtrl.getModifiedStringDataValue().first).toBe(true)

            // Throwing async group fails validation
            expect(inlineForm.validateDetailed().isValid).toBe(false)

            // Test SchemaIndexedGroupController
            val idxCtrl = inlineForm.findField("idxGrp") as SchemaIndexedGroupController
            idxCtrl.indexSelect.onSelectionChanged?.invoke("1")
            expect(idxCtrl.findNestedController("val")).toBeNotNull()
            expect(idxCtrl.findNestedController("0.val")).toBeNotNull()
            expect(idxCtrl.findNestedController("[1].val")).toBeNotNull()
            idxCtrl.savedValue = listOf(mapOf("val" to 2), mapOf("val" to 3))
            expect(idxCtrl.isChanged).toBe(true)
            idxCtrl.save()
            expect(idxCtrl.isChanged).toBe(false)
            idxCtrl.applyConstraint(SchemaConstraintTarget.LABEL, "Slots")
            idxCtrl.applyConstraint(SchemaConstraintTarget.DESCRIPTION, "Slots desc")
            idxCtrl.applyConstraint(SchemaConstraintTarget.ENABLED, false)
            expect(idxCtrl.isEnabled).toBe(false)
            idxCtrl.applyConstraint(SchemaConstraintTarget.ENABLED, true)
            idxCtrl.resetToDefault()
            val idxDisp = idxCtrl.onChange {}
            idxDisp.dispose()

            // Test SchemaGroupController & SchemaSeparatorController
            val grpCtrl = inlineForm.findField("grp") as SchemaGroupController
            grpCtrl.applyConstraint(SchemaConstraintTarget.LABEL, "New Grp")
            grpCtrl.applyConstraint(SchemaConstraintTarget.DESCRIPTION, "New Grp Desc")
            grpCtrl.applyConstraint(SchemaConstraintTarget.ENABLED, false)
            grpCtrl.applyConstraint(SchemaConstraintTarget.ENABLED, true)
            grpCtrl.savedValue = mapOf("sub" to "s0")
            expect(grpCtrl.getModifiedDataValue().first).toBe(true)
            expect(grpCtrl.getModifiedStringDataValue().first).toBe(true)
            val grpDisp = grpCtrl.onChange {}
            grpDisp.dispose()

            val sepCtrl = inlineForm.findField("sep") as SchemaSeparatorController
            sepCtrl.applyConstraint(SchemaConstraintTarget.DESCRIPTION, "Updated sep")
            sepCtrl.applyConstraint(SchemaConstraintTarget.ENABLED, false)
            expect(sepCtrl.getModifiedDataValue().first).toBe(false)
            expect(sepCtrl.getModifiedStringDataValue().first).toBe(false)
            sepCtrl.onChange {}.dispose()

            // Update nested path via updateValues & check getSavedData / getModifiedStringData
            inlineForm.updateValues(mapOf("flag" to false, "grp.sub" to "updated-sub", "idxGrp[0].val" to 9))
            expect(customHandlerCalls >= 1).toBe(true)
            expect(inlineForm.getModifiedStringData().containsKey("grp")).toBe(true)
            expect(inlineForm.getSavedData().containsKey("unsec")).toBe(true)
            expect(inlineForm.findField("")).toBeNull()
            expect(inlineForm.findField("missing.path")).toBeNull()
            changeDisp.dispose()

            // bindDataClass / toDataClass unregistered check
            reifiedForm.bindDataClass(AdvConfigModel("bound.host", 7777), markAsSaved = true)
            expect(reifiedForm.toDataClass<AdvConfigModel>()).toEqual(AdvConfigModel("bound.host", 7777))
            var unregBindThrew = false
            try {
                reifiedForm.bindDataClass(UnregisteredAdvModel(5))
            } catch (_: IllegalStateException) {
                unregBindThrew = true
            }
            expect(unregBindThrew).toBe(true)

            // SchemaPreferenceCodec binary, single-key, per-field, legacy, and default fallback
            val store = PreferenceStore("adv_schema_pref_cov")
            val binVal = SchemaPreferenceCodec.toBinaryValue(AdvConfigDescriptor.schema, mapOf("host" to "bin.host", "port" to 1234))
            val decodedBin = SchemaPreferenceCodec.fromBinaryValue(AdvConfigDescriptor.schema, binVal)
            expect(decodedBin["host"]).toBe("bin.host")

            SchemaPreferenceCodec.saveTo(store, "single_key", AdvConfigDescriptor.schema, mapOf("host" to "single.host", "port" to 2222), perFieldKeys = false)
            val loadedSingle = SchemaPreferenceCodec.loadFrom(store, "single_key", AdvConfigDescriptor.schema)
            expect(loadedSingle["host"]).toBe("single.host")

            val fallbackDefaults = SchemaPreferenceCodec.loadFrom(store, "nonexistent_prefix", AdvConfigDescriptor.schema)
            expect(fallbackDefaults["host"]).toBe("localhost")

            // Legacy key migration in PreferenceStore
            val legacySchema = ObjectSchema(
                id = "legacy_pref",
                nodes = listOf(StringFieldSpec("newKey", defaultValue = "def", legacyKeys = listOf("oldKey")))
            )
            store.putValue("leg.oldKey", BinaryValue.ofString("migrated"))
            val loadedLegacy = SchemaPreferenceCodec.loadFrom(store, "leg", legacySchema)
            expect(loadedLegacy["newKey"]).toBe("migrated")
        } finally {
            SchemaRegistry.unregister(AdvConfigDescriptor.schema.id)
            SchemaUiRendererRegistry.clear()
        }
    }
}
