package com.nexustools.genericui.ext.schema

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.form.ComboBox
import com.nexustools.genericui.component.form.NumberField
import com.nexustools.genericui.component.form.PasswordField
import com.nexustools.genericui.component.form.Slider
import com.nexustools.genericui.component.form.TextArea
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.BooleanFieldSpec
import com.nexustools.knode.schema.ColorFieldSpec
import com.nexustools.knode.schema.CubicBezierFieldSpec
import com.nexustools.knode.schema.CustomFieldSpec
import com.nexustools.knode.schema.DoubleFieldSpec
import com.nexustools.knode.schema.IntFieldSpec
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

private data class Wave9CfgModel(
    val name: String = "default-name",
    val count: Int = 5
)

private data class Wave9UnregisteredModel(
    val x: Int = 1
)

private object Wave9CfgDescriptor : SchemaDescriptor<Wave9CfgModel> {
    override val schema: ObjectSchema = ObjectSchema(
        id = "wave9_cfg_desc",
        title = "",
        presets = listOf(
            SchemaPreset("fast", "Fast", values = mapOf("name" to "fast-node", "count" to 16))
        ),
        nodes = listOf(
            StringFieldSpec("name", "Name", defaultValue = "default-name", required = true),
            IntFieldSpec("count", "Count", defaultValue = 5, min = 1, max = 100)
        )
    )

    override fun defaultInstance(): Wave9CfgModel = Wave9CfgModel()

    override fun toValueMap(instance: Wave9CfgModel): Map<String, Any?> = linkedMapOf(
        "name" to instance.name,
        "count" to instance.count
    )

    override fun fromValueMap(values: Map<String, Any?>): Wave9CfgModel = Wave9CfgModel(
        name = values["name"]?.toString() ?: "default-name",
        count = (values["count"] as? Number)?.toInt() ?: 5
    )

    override fun toBinaryValue(instance: Wave9CfgModel): BinaryValue =
        SchemaBinaryCodec.toBinaryValue(schema, toValueMap(instance))

    override fun fromBinaryValue(value: BinaryValue): Wave9CfgModel =
        fromValueMap(SchemaBinaryCodec.fromBinaryValue(schema, value))

    override fun toJson(instance: Wave9CfgModel): String =
        SchemaJsonCodec.encodeValues(schema, toValueMap(instance))

    override fun fromJson(json: String): Wave9CfgModel =
        fromValueMap(SchemaJsonCodec.decodeValues(schema, json))
}

private fun collectWave9Tree(root: AbstractComponent): List<AbstractComponent> {
    val out = mutableListOf<AbstractComponent>()
    fun walk(node: AbstractComponent) {
        out.add(node)
        if (node is AbstractContainer) {
            for (child in node.children) {
                walk(child)
            }
        }
    }
    walk(root)
    return out
}

@JestSuite
val wave9SchemaCoverageSuite: JestSuiteNode = jestSuite("Wave9SchemaCoverageTest") {

    it("covers SchemaExtension overloads, RgbaColorConverter, SchemaModal, and SchemaModal.Companion.forData") {
        SchemaUiRendererRegistry.clear()
        SchemaRegistry.register(Wave9CfgDescriptor)
        try {
            SchemaExtension.install()
            val converter = SchemaValueCodec.externalColorConverter()
            expect(converter).toBeNotNull()
            if (converter != null) {
                val color = RgbaColor(17, 34, 51, 128)
                expect(converter.canConvert(color)).toBe(true)
                expect(converter.canConvert(42)).toBe(false)
                val comps = converter.toRgbaComponents(color)
                expect(comps).toBeNotNull()
                expect(converter.toRgbaComponents("not-a-color")).toBeNull()
                expect(converter.fromRgbaComponents(1, 2, 3, 255)).toEqual(RgbaColor(1, 2, 3, 255))
            }

            // SchemaExtension.createForm with default arguments and explicit arguments across overloads
            val formSchemaDefault = SchemaExtension.createForm(Wave9CfgDescriptor.schema)
            expect(formSchemaDefault.getData()["name"]).toEqual("default-name")

            val formDescNull = SchemaExtension.createForm(Wave9CfgDescriptor)
            expect(formDescNull.toDataClass(Wave9CfgDescriptor)).toEqual(Wave9CfgModel())

            val formDescNonNull = SchemaExtension.createForm(
                descriptor = Wave9CfgDescriptor,
                initialInstance = Wave9CfgModel("custom-inst", 42),
                layoutMode = SchemaLayoutMode.RESPONSIVE_GRID,
                showHeader = false,
                labelTranslator = { "T:$it" }
            )
            expect(formDescNonNull.toDataClass(Wave9CfgDescriptor)).toEqual(Wave9CfgModel("custom-inst", 42))

            val formReifiedDefault = SchemaExtension.createForm<Wave9CfgModel>()
            expect(formReifiedDefault.toDataClass<Wave9CfgModel>()).toEqual(Wave9CfgModel())

            var unregReifiedToDataThrew = false
            try {
                formReifiedDefault.toDataClass<Wave9UnregisteredModel>()
            } catch (_: IllegalStateException) {
                unregReifiedToDataThrew = true
            }
            expect(unregReifiedToDataThrew).toBe(true)

            // SchemaExtension.createModal across descriptor & reified overloads (null vs non-null callbacks/instances)
            val modalSchemaMin = SchemaExtension.createModal(Wave9CfgDescriptor.schema)
            expect(modalSchemaMin.title).toEqual("wave9_cfg_desc")
            modalSchemaMin.applyButton.triggerClick()
            modalSchemaMin.cancelButton.triggerClick()

            var descApplied: Wave9CfgModel? = null
            var descCancelled = false
            val modalDescWithCallbacks = SchemaExtension.createModal(
                descriptor = Wave9CfgDescriptor,
                initialInstance = Wave9CfgModel("desc-init", 12),
                modalTitle = "Descriptor Modal",
                applyButtonText = "Save",
                cancelButtonText = "Dismiss",
                resetDefaultsButtonText = "Defaults",
                headerSlot = Label("DescHeader"),
                previewSlot = Label("DescPreview"),
                validateOnApply = true,
                closeOnApply = false,
                onApply = { descApplied = it },
                onCancel = { descCancelled = true }
            )
            expect(modalDescWithCallbacks.title).toEqual("Descriptor Modal")
            // Blank preset selection should be ignored, valid preset applied
            modalDescWithCallbacks.presetSelect?.onSelectionChanged?.invoke("")
            modalDescWithCallbacks.presetSelect?.onSelectionChanged?.invoke("fast")
            expect(modalDescWithCallbacks.form.getData()["name"]).toEqual("fast-node")
            // Trigger applyButton while valid
            modalDescWithCallbacks.applyButton.triggerClick()
            expect(descApplied).toEqual(Wave9CfgModel("fast-node", 16))
            // Reset defaults & cancel
            modalDescWithCallbacks.resetDefaultsButton?.triggerClick()
            expect(modalDescWithCallbacks.form.getData()["count"]).toEqual(5)
            modalDescWithCallbacks.cancelButton.triggerClick()
            expect(descCancelled).toBe(true)

            // Descriptor modal with null initialInstance & null onApply & null onCancel
            val modalDescMin = SchemaExtension.createModal(Wave9CfgDescriptor)
            expect(modalDescMin.title).toEqual("wave9_cfg_desc")
            modalDescMin.applyButton.triggerClick()

            // Reified createModal with minimal args + unregistered error
            val modalReifiedMin = SchemaExtension.createModal<Wave9CfgModel>()
            modalReifiedMin.applyButton.triggerClick()

            var unregCreateModalThrew = false
            try {
                SchemaExtension.createModal<Wave9UnregisteredModel>()
            } catch (_: IllegalStateException) {
                unregCreateModalThrew = true
            }
            expect(unregCreateModalThrew).toBe(true)

            // SchemaModal.Companion.forData (descriptor & reified, with & without callbacks)
            var forDataApplied: Wave9CfgModel? = null
            var forDataCancelled = false
            val forDataDesc = SchemaModal.forData(
                descriptor = Wave9CfgDescriptor,
                modalTitle = "ForData Desc",
                onApply = { forDataApplied = it },
                onCancel = { forDataCancelled = true }
            )
            expect(forDataDesc.title).toEqual("ForData Desc")
            forDataDesc.applyButton.triggerClick()
            expect(forDataApplied).toEqual(Wave9CfgModel())
            forDataDesc.cancelButton.triggerClick()
            expect(forDataCancelled).toBe(true)

            val forDataDescMin = SchemaModal.forData(Wave9CfgDescriptor)
            forDataDescMin.applyButton.triggerClick()

            var forDataReifiedApplied: Wave9CfgModel? = null
            val forDataReified = SchemaModal.forData<Wave9CfgModel>(
                onApply = { forDataReifiedApplied = it }
            )
            forDataReified.form.findField("name")?.value = "typed-ok"
            forDataReified.applyButton.triggerClick()
            expect(forDataReifiedApplied?.name).toEqual("typed-ok")

            val forDataReifiedMin = SchemaModal.forData<Wave9CfgModel>()
            forDataReifiedMin.applyButton.triggerClick()

            var unregForDataThrew = false
            try {
                SchemaModal.forData<Wave9UnregisteredModel>()
            } catch (_: IllegalStateException) {
                unregForDataThrew = true
            }
            expect(unregForDataThrew).toBe(true)

            // SchemaModal validateOnApply=false even when invalid still fires onApply;
            // validateOnApply=true with invalid blocks apply and displays banner
            var rawAppliedCount = 0
            val noPresetsModal = SchemaModal(
                schema = ObjectSchema(
                    id = "no_presets_id",
                    title = "",
                    nodes = listOf(StringFieldSpec("req", "Req", defaultValue = "", required = true))
                ),
                showPresetSelector = true,
                showResetDefaultsButton = false,
                validateOnApply = true,
                closeOnApply = true,
                onApply = { _, _ -> rawAppliedCount++ }
            )
            expect(noPresetsModal.presetSelect).toBeNull()
            expect(noPresetsModal.resetDefaultsButton).toBeNull()
            noPresetsModal.applyButton.triggerClick()
            expect(rawAppliedCount).toEqual(0)
            expect(noPresetsModal.form.bannerAlert.isVisible).toBe(true)

            val skipValidateModal = SchemaModal(
                schema = ObjectSchema(
                    id = "skip_val",
                    title = "SkipVal",
                    nodes = listOf(StringFieldSpec("req", "Req", defaultValue = "", required = true))
                ),
                validateOnApply = false,
                closeOnApply = false,
                onApply = { _, _ -> rawAppliedCount++ }
            )
            skipValidateModal.applyButton.triggerClick()
            expect(rawAppliedCount).toEqual(1)
        } finally {
            SchemaRegistry.unregister(Wave9CfgDescriptor.schema.id)
            SchemaUiRendererRegistry.clear()
        }
    }

    it("covers SchemaForm edge paths, async rules, parent refs, reentrant loop guard, and validateDetailed") {
        var asyncAccept1: ((Any?) -> Unit)? = null
        var asyncCalls = 0
        val schema = ObjectSchema(
            id = "wave9_form_edge",
            title = "",
            description = null,
            sections = listOf(
                SchemaSectionSpec("secA", "Section A", description = null),
                SchemaSectionSpec("secB", "", description = "Only desc")
            ),
            presets = listOf(
                SchemaPreset("p1", "Preset 1", values = mapOf("parentMirror" to "preset-val"))
            ),
            nodes = listOf(
                StringFieldSpec("parentMirror", "Parent Mirror", defaultValue = "init"),
                StringFieldSpec("loopA", "Loop A", defaultValue = "a"),
                StringFieldSpec("loopB", "Loop B", defaultValue = "b"),
                StringFieldSpec("reqHidden", "Req Hidden", defaultValue = "", required = true, visibleWhen = SchemaCondition.IsTrue("showHidden"), sectionId = "secA"),
                BooleanFieldSpec("showHidden", "Show Hidden", defaultValue = false, sectionId = "secA"),
                IntFieldSpec("clampedCol", "Clamped", defaultValue = 1, colSpan = 99, sectionId = "secB"),
                SchemaGroupSpec(
                    key = "nestedGrp",
                    label = "Nested Group",
                    children = listOf(
                        StringFieldSpec("innerReq", "Inner Req", defaultValue = "", required = true),
                        SelectFieldSpec(
                            key = "parentDepSelect",
                            label = "Parent Dep",
                            queryFilterRefs = mapOf("mirror" to SchemaFilterValue.FieldRef(".parentMirror", required = false)),
                            optionsProvider = { ctx ->
                                val parentVal = ctx.parent?.getString("parentMirror") ?: "none"
                                listOf(SchemaOption(parentVal, "P:$parentVal"))
                            }
                        )
                    )
                ),
                SchemaIndexedGroupSpec(
                    key = "idx",
                    label = "Idx",
                    count = 2,
                    bordered = false,
                    children = listOf(
                        StringFieldSpec("slotVal", "Slot Val", defaultValue = "", required = true)
                    )
                ),
                SchemaAsyncGroupSpec(
                    key = "asyncOk",
                    label = "Async OK",
                    loader = {
                        SchemaAsyncResult.async { ok, _ ->
                            ok(listOf(StringFieldSpec("aField", defaultValue = "ok")))
                        }
                    }
                )
            ),
            reactiveRules = listOf(
                SchemaReactiveRule(
                    targetPath = "parentMirror",
                    targetConstraint = SchemaConstraintTarget.LABEL,
                    sourcePaths = listOf("showHidden"),
                    asyncEvaluator = {
                        asyncCalls++
                        SchemaAsyncResult.async { ok, _ -> asyncAccept1 = ok }
                    }
                ),
                // Mutual loop to exercise reconcileDepth >= 8 guard
                SchemaReactiveRule(
                    targetPath = "loopB",
                    targetConstraint = SchemaConstraintTarget.DEFAULT_VALUE,
                    sourcePaths = listOf("loopA"),
                    syncEvaluator = { ctx -> "${ctx.getString("loopA")}_1" }
                ),
                SchemaReactiveRule(
                    targetPath = "loopA",
                    targetConstraint = SchemaConstraintTarget.DEFAULT_VALUE,
                    sourcePaths = listOf("loopB"),
                    syncEvaluator = { ctx -> "${ctx.getString("loopB")}_2" }
                )
            )
        )

        var customCalls = 0
        var mountedGrpCalls = 0
        val form = SchemaForm(
            schema = schema,
            layoutMode = SchemaLayoutMode.RESPONSIVE_GRID,
            showHeader = true,
            parentContextProvider = {
                SchemaEvalContext(values = mapOf("ext" to "from-parent"), index = 7)
            },
            groupMountCallbacks = mapOf("nestedGrp" to { mountedGrpCalls++ })
        )
        form.customConstraintHandler = { _, _, _ -> customCalls++ }
        expect(mountedGrpCalls).toEqual(1)

        // Banner message + hide
        form.setBannerMessage("Info", BootstrapType.INFO)
        expect(form.bannerAlert.isVisible).toBe(true)
        form.hideBannerMessage()
        expect(form.bannerAlert.isVisible).toBe(false)

        // findField boundary cases
        expect(form.findField("   ")).toBeNull()
        expect(form.findField("nestedGrp.")?.key).toEqual("nestedGrp")
        expect(form.findField("parentMirror.missing")).toBeNull()

        // Parent context check
        val evalCtx = form.buildEvalContext()
        expect(evalCtx.index).toEqual(7)
        expect(evalCtx.parent?.getString("ext")).toEqual("from-parent")

        // Stale async generation is ignored; latest generation applies
        form.findField("showHidden")?.value = true
        val firstAccept = asyncAccept1
        form.findField("showHidden")?.value = false
        val secondAccept = asyncAccept1
        expect(asyncCalls >= 2).toBe(true)
        firstAccept?.invoke("StaleLabel")
        expect(form.findField("parentMirror")?.labelComponent?.text != "StaleLabel").toBe(true)
        secondAccept?.invoke("FreshLabel")
        expect(form.findField("parentMirror")?.labelComponent?.text).toEqual("FreshLabel")

        // Trigger mutual reactive loop (should terminate safely at reconcileDepth >= 8)
        form.findField("loopA")?.value = "seed"

        // applyPreset found & missing + SchemaPreset overload
        expect(form.applyPreset("nope")).toBe(false)
        expect(form.applyPreset("p1")).toBe(true)
        expect(form.findField("parentMirror")?.value).toEqual("preset-val")
        form.applyPreset(SchemaPreset("inline", "Inline", values = mapOf("parentMirror" to "direct")))
        expect(form.findField("parentMirror")?.value).toEqual("direct")

        // Refresh parent-referenced nested select inside nestedGrp
        val depSel = form.findField("nestedGrp.parentDepSelect") as SelectSchemaFieldController
        expect(depSel.selectWidget.options.any { it.value == "direct" }).toBe(true)

        // setData(markAsSaved = false) skips missing keys; setData(markAsSaved = true) restores defaults
        form.setData(mapOf("parentMirror" to "partial-keep"), markAsSaved = false)
        expect(form.findField("parentMirror")?.value).toEqual("partial-keep")
        form.setData(emptyMap(), markAsSaved = true)
        expect(form.findField("parentMirror")?.value).toEqual("init")

        // updateSavedBaseline across group, indexed group, async group, scalar
        form.updateSavedBaseline(
            mapOf(
                "parentMirror" to "init",
                "nestedGrp" to mapOf("innerReq" to ""),
                "idx" to listOf(mapOf("slotVal" to ""), mapOf("slotVal" to "")),
                "asyncOk" to mapOf("aField" to "ok")
            )
        )

        // validateDetailed reports group nested error + indexed group error while skipping hidden field
        val detail = form.validateDetailed()
        expect(detail.isValid).toBe(false)
        expect(detail.fieldErrors.containsKey("nestedGrp.innerReq")).toBe(true)
        expect(detail.fieldErrors.containsKey("idx")).toBe(true)
        expect(detail.fieldErrors.containsKey("reqHidden")).toBe(false)

        // Fix errors & re-validate
        form.findField("nestedGrp.innerReq")?.value = "ok"
        form.findField("idx[0].slotVal")?.value = "s0"
        form.findField("idx[1].slotVal")?.value = "s1"
        expect(form.validateDetailed().isValid).toBe(true)

        // Listener double dispose is idempotent
        var changeCalls = 0
        val disp = form.onChange { _, _ -> changeCalls++ }
        form.findField("parentMirror")?.value = "x1"
        expect(changeCalls >= 1).toBe(true)
        disp.dispose()
        disp.dispose()
        val before = changeCalls
        form.findField("parentMirror")?.value = "x2"
        expect(changeCalls).toEqual(before)

        // Tabbed without sections + explicit title
        val tabbedNoSecTitle = SchemaForm(
            ObjectSchema(id = "tab_title", title = "My Tab Title", nodes = listOf(StringFieldSpec("a", defaultValue = "1"))),
            layoutMode = SchemaLayoutMode.TABBED
        )
        expect(tabbedNoSecTitle.tabContainer?.entries?.size).toEqual(1)

        // Stacked with sections having description vs blank title
        val stackedWithSec = SchemaForm(
            ObjectSchema(
                id = "stacked_sec",
                title = "Stacked",
                sections = listOf(SchemaSectionSpec("s1", "Sec One", description = "Sec Desc")),
                nodes = listOf(
                    StringFieldSpec("unsec", defaultValue = "u"),
                    StringFieldSpec("secField", defaultValue = "s", sectionId = "s1")
                )
            ),
            layoutMode = SchemaLayoutMode.STACKED,
            showHeader = false
        )
        expect(stackedWithSec.children.isNotEmpty()).toBe(true)
    }

    it("covers String, Double, Color, and SchemaBaseFieldController edge branches") {
        var dynamicSuggestions = listOf("alpha", "beta")
        val schema = ObjectSchema(
            id = "wave9_scalar_fields",
            title = "Scalars",
            nodes = listOf(
                StringFieldSpec(
                    key = "secretStr",
                    label = "Secret",
                    defaultValue = "abc",
                    maxLength = 5,
                    secret = true,
                    placeholder = "pass"
                ),
                StringFieldSpec(
                    key = "multiStr",
                    label = "Multi",
                    defaultValue = "line1",
                    maxLength = 6,
                    multiline = true,
                    rows = 4
                ),
                StringFieldSpec(
                    key = "filePathStr",
                    label = "File",
                    defaultValue = "/tmp/a.txt",
                    widgetHint = SchemaWidgetHint.FILE_PATH,
                    fileFilters = listOf(SchemaFileFilter("Text", listOf("txt")))
                ),
                StringFieldSpec(
                    key = "folderPathStr",
                    label = "Folder",
                    defaultValue = "/tmp",
                    widgetHint = SchemaWidgetHint.FOLDER_PATH
                ),
                StringFieldSpec(
                    key = "suggestStr",
                    label = "Suggest",
                    defaultValue = "custom-cur",
                    maxLength = 8,
                    suggestionsProvider = { dynamicSuggestions }
                ),
                StringFieldSpec(
                    key = "reqBlankLabel",
                    label = "",
                    defaultValue = "ok",
                    required = true,
                    validators = listOf(SchemaValidator.MinLength(2))
                ),
                DoubleFieldSpec(
                    key = "floatStepper",
                    label = "Float Stepper",
                    defaultValue = 1.5,
                    min = 0.0,
                    max = 4.0,
                    step = 0.5,
                    isFloat = true,
                    widgetHint = SchemaWidgetHint.STEPPER,
                    quickChips = listOf(2.5)
                ),
                DoubleFieldSpec(
                    key = "sliderNoBounds",
                    label = "Slider Default Bounds",
                    defaultValue = 10.0,
                    widgetHint = SchemaWidgetHint.SLIDER_WITH_FIELD
                ),
                ColorFieldSpec(
                    key = "plainColor",
                    label = "Plain Color",
                    defaultValue = "#224466",
                    allowAlpha = false
                )
            )
        )

        val form = SchemaForm(schema, layoutMode = SchemaLayoutMode.COMPACT_INLINE)

        // String secret & multiline input clamping + null value
        val secretCtrl = form.findField("secretStr") as StringSchemaFieldController
        val pwWidget = collectWave9Tree(secretCtrl.rootComponent).filterIsInstance<PasswordField>().first()
        pwWidget.onValueChanged?.invoke("123456789")
        expect(secretCtrl.value).toEqual("12345")
        secretCtrl.value = "toolong"
        expect(secretCtrl.validate(SchemaEvalContext())).toBe(false)
        secretCtrl.value = null
        expect(secretCtrl.value).toEqual("")
        secretCtrl.isEnabled = false
        expect(pwWidget.isEnabled).toBe(false)
        secretCtrl.isEnabled = true

        val multiCtrl = form.findField("multiStr") as StringSchemaFieldController
        val areaWidget = collectWave9Tree(multiCtrl.rootComponent).filterIsInstance<TextArea>().first()
        areaWidget.onValueChanged?.invoke("abcdefgh")
        expect(multiCtrl.value).toEqual("abcdef")
        multiCtrl.applyConstraint(SchemaConstraintTarget.PLACEHOLDER, "Type lines")
        expect(areaWidget.placeholder).toEqual("Type lines")

        // File & folder path browse buttons enabled/disabled + PLACEHOLDER
        val fileCtrl = form.findField("filePathStr") as StringSchemaFieldController
        val fileButtons = collectWave9Tree(fileCtrl.rootComponent).filterIsInstance<Button>()
        expect(fileButtons.size).toEqual(1)
        fileCtrl.isEnabled = false
        expect(fileButtons.first().isEnabled).toBe(false)
        fileCtrl.isEnabled = true

        // ComboBox suggestions prepends unlisted currentVal + clamps long selection + OPTIONS constraint (SchemaOption + raw String)
        val suggestCtrl = form.findField("suggestStr") as StringSchemaFieldController
        val combo = collectWave9Tree(suggestCtrl.rootComponent).filterIsInstance<ComboBox>().first()
        expect(combo.options.any { it.value == "custom-cur" }).toBe(true)
        combo.onSelectionChanged?.invoke("1234567890")
        expect(suggestCtrl.value).toEqual("12345678")
        dynamicSuggestions = listOf("gamma")
        suggestCtrl.refreshOptions(SchemaEvalContext())
        expect(combo.options.any { it.value == "gamma" }).toBe(true)
        suggestCtrl.applyConstraint(SchemaConstraintTarget.OPTIONS, listOf(SchemaOption("opt1", "Opt 1"), "rawOpt2"))
        expect(combo.options.any { it.value == "rawOpt2" }).toBe(true)

        // BaseFieldController: blank label + DEFAULT_VALUE constraint when modified vs unmodified + double dispose
        val reqCtrl = form.findField("reqBlankLabel") as StringSchemaFieldController
        var baseChanges = 0
        val baseDisp = reqCtrl.onChange { baseChanges++ }
        reqCtrl.applyConstraint(SchemaConstraintTarget.DEFAULT_VALUE, "new-def")
        expect(reqCtrl.value).toEqual("new-def")
        reqCtrl.value = "user-edited"
        reqCtrl.applyConstraint(SchemaConstraintTarget.DEFAULT_VALUE, "ignored-overwrite")
        expect(reqCtrl.value).toEqual("user-edited")
        reqCtrl.resetToDefault()
        expect(reqCtrl.value).toEqual("ignored-overwrite")
        reqCtrl.applyConstraint(SchemaConstraintTarget.LABEL, "")
        expect(reqCtrl.labelHeaderContainer.isVisible).toBe(false)
        reqCtrl.applyConstraint(SchemaConstraintTarget.LABEL, "Named")
        expect(reqCtrl.labelComponent.text).toEqual("Named *")
        reqCtrl.applyConstraint(SchemaConstraintTarget.DESCRIPTION, "")
        expect(reqCtrl.descriptionLabel.isVisible).toBe(false)
        baseDisp.dispose()
        baseDisp.dispose()

        // DoubleSchemaFieldController: Float stepper buttons, chips, number input, MIN/MAX/STEP constraints
        val dblCtrl = form.findField("floatStepper") as DoubleSchemaFieldController
        expect(dblCtrl.value is Float).toBe(true)
        expect(dblCtrl.stringValue).toEqual("1.5")
        val dblButtons = collectWave9Tree(dblCtrl.rootComponent).filterIsInstance<Button>()
        // -, +, and chip 2.5
        dblButtons[0].triggerClick() // 1.5 - 0.5 = 1.0
        expect(abs((dblCtrl.value as Number).toDouble() - 1.0) < 1e-4).toBe(true)
        dblButtons[1].triggerClick() // 1.0 + 0.5 = 1.5
        expect(abs((dblCtrl.value as Number).toDouble() - 1.5) < 1e-4).toBe(true)
        dblButtons[2].triggerClick() // chip 2.5
        expect(abs((dblCtrl.value as Number).toDouble() - 2.5) < 1e-4).toBe(true)
        val numField = collectWave9Tree(dblCtrl.rootComponent).filterIsInstance<NumberField>().first()
        numField.onValueChanged?.invoke("not-a-number")
        numField.onValueChanged?.invoke("3.25")
        expect(abs((dblCtrl.value as Number).toDouble() - 3.25) < 1e-4).toBe(true)
        dblCtrl.setValueAndSaved(2.0)
        expect(dblCtrl.isChanged).toBe(false)
        dblCtrl.applyConstraint(SchemaConstraintTarget.MIN, "2.5")
        expect(abs((dblCtrl.value as Number).toDouble() - 2.5) < 1e-4).toBe(true)
        dblCtrl.applyConstraint(SchemaConstraintTarget.MAX, null)
        dblCtrl.applyConstraint(SchemaConstraintTarget.MIN, null)
        dblCtrl.applyConstraint(SchemaConstraintTarget.STEP, -1.0) // ignored when <= 0
        dblCtrl.applyConstraint(SchemaConstraintTarget.STEP, "0.25")
        dblCtrl.applyConstraint(SchemaConstraintTarget.PLACEHOLDER, "ignored")
        dblCtrl.isEnabled = false
        expect(dblButtons.all { !it.isEnabled }).toBe(true)
        dblCtrl.isEnabled = true

        // Slider with default min/max=null
        val sliderCtrl = form.findField("sliderNoBounds") as DoubleSchemaFieldController
        val slider = collectWave9Tree(sliderCtrl.rootComponent).filterIsInstance<Slider>().first()
        slider.onValueChanged?.invoke(25.0)
        expect(sliderCtrl.value).toEqual(25.0)

        // Color controller null / bad fallback + external conversion disabled
        val colorCtrl = form.findField("plainColor") as ColorSchemaFieldController
        colorCtrl.value = null
        expect(colorCtrl.value).toEqual("#224466")
        colorCtrl.value = "not-valid-css"
        expect(colorCtrl.value).toEqual("#224466")
        colorCtrl.isEnabled = false
        expect(colorCtrl.isEnabled).toBe(false)
    }

    it("covers Group, IndexedGroup, AsyncGroup, Separator, PolymorphicRowList, OrderedMultiSelect, and Factory errors") {
        var asyncMultiCb: ((List<SchemaOption>) -> Unit)? = null
        var asyncMultiErr: ((Throwable) -> Unit)? = null

        val schema = ObjectSchema(
            id = "wave9_containers_and_lists",
            title = "Containers",
            nodes = listOf(
                SchemaSeparatorSpec(key = "bareSep", label = "", description = null, showLine = false),
                SchemaGroupSpec(
                    key = "grpCollapsedNoLabel",
                    label = "",
                    collapsible = true,
                    defaultExpanded = false,
                    children = listOf(StringFieldSpec("sub", "Sub", defaultValue = "s1"))
                ),
                SchemaGroupSpec(
                    key = "grpBorderedNoLabel",
                    label = "",
                    bordered = true,
                    children = listOf(StringFieldSpec("bsub", "BSub", defaultValue = "b1"))
                ),
                SchemaGroupSpec(
                    key = "grpFlatNoLabel",
                    label = "",
                    collapsible = false,
                    bordered = false,
                    children = listOf(StringFieldSpec("fsub", "FSub", defaultValue = "f1"))
                ),
                SchemaIndexedGroupSpec(
                    key = "idxRaw",
                    label = "",
                    count = 2,
                    bordered = false,
                    serializeAsJsonString = false,
                    children = listOf(IntFieldSpec("n", "N", defaultValue = 1, min = 0))
                ),
                SchemaAsyncGroupSpec(
                    key = "asyncNullMsgFail",
                    label = "",
                    bordered = true,
                    loader = { SchemaAsyncResult.failed(RuntimeException()) }
                ),
                SchemaAsyncGroupSpec(
                    key = "asyncCollapNoLabel",
                    label = "",
                    collapsible = true,
                    loader = {
                        SchemaAsyncResult.async { ok, _ ->
                            ok(listOf(StringFieldSpec("loaded", defaultValue = "yes")))
                        }
                    }
                ),
                SchemaAsyncGroupSpec(
                    key = "asyncPendingDisable",
                    label = "",
                    collapsible = false,
                    bordered = false,
                    loader = { SchemaAsyncResult.async { _, _ -> } }
                ),
                PolymorphicRowListFieldSpec(
                    key = "polySingle",
                    label = "Poly Single",
                    required = true,
                    maxRows = 2,
                    allowReordering = false,
                    allowDeletion = false,
                    serializeAsJsonString = false,
                    includeVariantIdInRow = false,
                    variants = listOf(
                        SchemaRowVariantSpec(
                            id = "only",
                            label = "Only",
                            slotFields = listOf(StringFieldSpec("val", "Val", defaultValue = "", required = true))
                        )
                    )
                ),
                PolymorphicRowListFieldSpec(
                    key = "polyInteractive",
                    label = "Poly Interactive",
                    allowReordering = true,
                    allowDeletion = true,
                    serializeAsJsonString = true,
                    variants = listOf(
                        SchemaRowVariantSpec("v1", "V1", listOf(StringFieldSpec("t", "T", defaultValue = "x"))),
                        SchemaRowVariantSpec("v2", "V2", listOf(IntFieldSpec("i", "I", defaultValue = 7)))
                    )
                ),
                StringFieldSpec("filterSrc", "Filter Src", defaultValue = ""),
                OrderedMultiSelectFieldSpec(
                    key = "multiAsync",
                    label = "Multi Async",
                    searchable = false,
                    required = true,
                    allowDuplicates = false,
                    allowDeletion = true,
                    serializeAsJsonString = false,
                    staticOptions = listOf(SchemaOption("pre", "Pre")),
                    queryFilterRefs = mapOf("q" to SchemaFilterValue.FieldRef("filterSrc", required = true)),
                    itemSeparatorProvider = { oneBased -> if (oneBased == 2) "Group 2" else null },
                    asyncOptionsLoader = { _, _ ->
                        SchemaAsyncResult.async { ok, err ->
                            asyncMultiCb = ok
                            asyncMultiErr = err
                        }
                    }
                )
            )
        )

        val form = SchemaForm(schema)

        // SchemaSeparatorController with blank initialLabel, null description, showLine=false
        val bareSepFromForm = form.findField("bareSep") as SchemaSeparatorController
        expect(bareSepFromForm.labelComponent?.text).toEqual("Bare Sep")
        val bareSep = SchemaSeparatorController(
            SchemaSeparatorSpec(key = "bareSep", label = "", description = null, showLine = false),
            initialLabel = ""
        )
        expect(bareSep.labelComponent).toBeNull()
        expect(bareSep.descriptionLabel).toBeNull()
        expect(bareSep.labelHeaderContainer.isVisible).toBe(false)
        expect(bareSep.value).toBeNull()
        expect(bareSep.savedValue).toBeNull()
        bareSep.value = "ignored"
        bareSep.savedValue = "ignored"
        expect(bareSep.isChanged).toBe(false)
        bareSep.setValueAndSaved("x")
        bareSep.save()
        bareSep.reset()
        bareSep.resetToDefault()
        expect(bareSep.validate(SchemaEvalContext())).toBe(true)
        bareSep.applyConstraint(SchemaConstraintTarget.PLACEHOLDER, "ignored")
        expect(bareSep.getModifiedDataValue().first).toBe(false)
        expect(bareSep.getModifiedStringDataValue().first).toBe(false)

        // SchemaGroupController unmodified + hidden + constraints
        val grp = form.findField("grpCollapsedNoLabel") as SchemaGroupController
        expect(grp.getModifiedDataValue().first).toBe(false)
        expect(grp.getModifiedStringDataValue().first).toBe(false)
        grp.applyConstraint(SchemaConstraintTarget.VISIBLE, false)
        expect(grp.validate(SchemaEvalContext())).toBe(true)
        grp.applyConstraint(SchemaConstraintTarget.VISIBLE, true)
        grp.applyConstraint(SchemaConstraintTarget.MAX, 10)
        grp.refreshOptions(SchemaEvalContext())
        grp.reconcileNestedContext(SchemaEvalContext())
        grp.setValueAndSaved(mapOf("sub" to "saved-1"))
        expect(grp.isChanged).toBe(false)
        grp.resetToDefault()
        expect((grp.value as Map<*, *>)["sub"]).toEqual("s1")

        // SchemaIndexedGroupController serializeAsJsonString=false & edge lookup/select
        val idx = form.findField("idxRaw") as SchemaIndexedGroupController
        expect(idx.value is List<*>).toBe(true)
        expect(idx.savedValue is List<*>).toBe(true)
        expect(idx.getModifiedDataValue().first).toBe(false)
        expect(idx.getModifiedStringDataValue().first).toBe(false)
        idx.indexSelect.onSelectionChanged?.invoke("not-int")
        idx.indexSelect.onSelectionChanged?.invoke("99")
        idx.indexSelect.onSelectionChanged?.invoke("0")
        idx.indexSelect.onSelectionChanged?.invoke("1")
        expect(idx.findNestedController("[99].n")).toBeNull()
        expect(idx.findNestedController("[1]")).toBeNull()
        expect(idx.findNestedController("bad.n")).toBeNull()
        idx.setValueAndSaved(listOf(mapOf("n" to 5), mapOf("n" to 6)))
        expect(idx.isChanged).toBe(false)
        idx.value = listOf(mapOf("n" to 8), mapOf("n" to 9))
        expect(idx.getModifiedDataValue().first).toBe(true)
        expect(idx.getModifiedStringDataValue().first).toBe(true)
        idx.applyConstraint(SchemaConstraintTarget.VISIBLE, false)
        expect(idx.validate(SchemaEvalContext())).toBe(true)
        idx.applyConstraint(SchemaConstraintTarget.VISIBLE, true)
        idx.refreshOptions(SchemaEvalContext())
        idx.reconcileNestedContext(SchemaEvalContext())
        idx.applyConstraint(SchemaConstraintTarget.MAX, 1)

        // SchemaAsyncGroupController pending disable + null-msg failure + post-resolve unmodified
        val asyncFail = form.findField("asyncNullMsgFail") as SchemaAsyncGroupController
        expect(asyncFail.validate(SchemaEvalContext())).toBe(false)

        val asyncResolved = form.findField("asyncCollapNoLabel") as SchemaAsyncGroupController
        expect(asyncResolved.getModifiedDataValue().first).toBe(false)
        expect(asyncResolved.getModifiedStringDataValue().first).toBe(false)
        asyncResolved.setDataValue(mapOf("loaded" to "v2"), markAsSaved = true)
        expect(asyncResolved.isChanged).toBe(false)
        asyncResolved.reset()
        asyncResolved.resetToDefault()
        asyncResolved.refreshOptions(SchemaEvalContext())
        asyncResolved.reconcileNestedContext(SchemaEvalContext())
        asyncResolved.applyConstraint(SchemaConstraintTarget.MAX, 1)

        val asyncPending = form.findField("asyncPendingDisable") as SchemaAsyncGroupController
        asyncPending.setValueAndSaved(mapOf("k" to "v"))
        expect(asyncPending.isChanged).toBe(false)
        expect(asyncPending.findNestedController("k")).toBeNull()
        asyncPending.isEnabled = false
        asyncPending.resetToDefault()

        // PolymorphicRowList: single variant, List output, add/move/remove edge cases & button triggers
        val polySingle = form.findField("polySingle") as PolymorphicRowListSchemaFieldController
        expect(polySingle.validate(SchemaEvalContext())).toBe(false) // required & empty
        expect(polySingle.addRow("unknown")).toBe(true)
        expect(polySingle.value is List<*>).toBe(true)
        // Nested slot is required and empty -> validation fails via slotCtrl.errorLabel
        expect(polySingle.validate(SchemaEvalContext())).toBe(false)
        polySingle.isEnabled = false
        expect(polySingle.addRow()).toBe(false)
        expect(polySingle.moveRowUp(0)).toBe(false)
        expect(polySingle.moveRowDown(0)).toBe(false)
        expect(polySingle.removeRowAt(0)).toBe(false)
        polySingle.isEnabled = true
        expect(polySingle.removeRowAt(0)).toBe(false) // allowDeletion=false
        expect(polySingle.moveRowUp(1)).toBe(false) // allowReordering=false
        expect(polySingle.moveRowDown(0)).toBe(false)

        val polyInt = form.findField("polyInteractive") as PolymorphicRowListSchemaFieldController
        polyInt.addButton.triggerClick()
        polyInt.variantPicker.selectedValue = "v2"
        polyInt.addButton.triggerClick()
        val polyButtons = collectWave9Tree(polyInt.rowsContainer).filterIsInstance<Button>()
        // Row 0 has up(disabled), down, del; Row 1 has up, down(disabled), del
        expect(polyButtons.size).toEqual(6)
        polyButtons[3].triggerClick() // move row 1 up
        polyButtons[1].triggerClick() // move row 0 down
        polyButtons[2].triggerClick() // delete row 0
        expect(polyInt.refreshOptions(SchemaEvalContext())).toEqual(Unit)

        // OrderedMultiSelect: unresolved required queryFilterRef -> empty; resolved + stale gen + async error + ITEM_SEPARATOR
        val multi = form.findField("multiAsync") as OrderedMultiSelectSchemaFieldController
        expect(multi.validate(SchemaEvalContext())).toBe(false)
        // Resolve filterSrc -> triggers async loader gen 1
        form.findField("filterSrc")?.value = "f1"
        val cb1 = asyncMultiCb
        // Change filterSrc again -> triggers gen 2, making cb1 stale
        form.findField("filterSrc")?.value = "f2"
        val cb2 = asyncMultiCb
        val err2 = asyncMultiErr
        cb1?.invoke(listOf(SchemaOption("stale", "Stale")))
        expect(multi.pickerSelect.options.none { it.value == "stale" }).toBe(true)
        cb2?.invoke(listOf(SchemaOption("a", "Alpha"), SchemaOption("b", "Beta"), SchemaOption("c", "Gamma")))
        expect(multi.addItem("a")).toBe(true)
        expect(multi.addItem("a")).toBe(false) // allowDuplicates = false
        expect(multi.addItem("b")).toBe(true)
        multi.applyConstraint(SchemaConstraintTarget.MAX, "bad-int")
        expect(multi.addItem("c")).toBe(true)
        // Row buttons & separators (Group 2 separator rendered for index 1 -> oneBased 2)
        val multiRowButtons = collectWave9Tree(multi.itemsContainer).filterIsInstance<Button>()
        expect(multiRowButtons.size).toEqual(9) // 3 items * (up, down, del)
        multiRowButtons[3].triggerClick() // move index 1 up
        multiRowButtons[1].triggerClick() // move index 0 down
        multiRowButtons[2].triggerClick() // delete index 0
        // Set MAX=1 below current 2 items -> triggers validation error
        multi.applyConstraint(SchemaConstraintTarget.MAX, 1)
        expect(multi.validate(SchemaEvalContext())).toBe(false)
        // Async failure sets errorLabel
        form.findField("filterSrc")?.value = "f3"
        asyncMultiErr?.invoke(IllegalStateException("Lookup failed"))
        expect(multi.errorLabel.isVisible).toBe(true)

        // SchemaNodeControllerFactory direct coverage: deferInitialOptionsLoad=false, missing renderer, missing hostForm, key-matched renderer
        val selectDefaultLoad = SchemaNodeControllerFactory.createFieldController(
            spec = SelectFieldSpec("s", "S", defaultValue = "x", staticOptions = listOf(SchemaOption("x", "X"))),
            labelText = "S",
            compactInline = false,
            hostForm = null,
            labelTranslator = null,
            customRenderers = emptyMap(),
            evalContextProvider = { SchemaEvalContext() }
        ) as SelectSchemaFieldController
        expect(selectDefaultLoad.selectWidget.options.size).toEqual(1)

        val customSpec = CustomFieldSpec("customKey", "Custom", rendererId = "missing-renderer")
        var missingRendererThrew = false
        try {
            SchemaNodeControllerFactory.createFieldController(
                spec = customSpec,
                labelText = "Custom",
                compactInline = false,
                hostForm = form,
                labelTranslator = null,
                customRenderers = emptyMap(),
                evalContextProvider = { SchemaEvalContext() }
            )
        } catch (_: IllegalStateException) {
            missingRendererThrew = true
        }
        expect(missingRendererThrew).toBe(true)

        val keyRenderer = object : SchemaCustomFieldRenderer {
            override val rendererId: String = "other-id"
            override fun createFieldController(
                spec: CustomFieldSpec,
                initialContext: SchemaEvalContext,
                labelText: String,
                hostForm: SchemaForm
            ): SchemaFieldController = StringSchemaFieldController(
                StringFieldSpec(spec.key, spec.label, defaultValue = "key-matched"),
                labelText,
                false
            )
        }
        var missingHostThrew = false
        try {
            SchemaNodeControllerFactory.createFieldController(
                spec = customSpec,
                labelText = "Custom",
                compactInline = false,
                hostForm = null,
                labelTranslator = null,
                customRenderers = mapOf("customKey" to keyRenderer),
                evalContextProvider = { SchemaEvalContext() }
            )
        } catch (_: IllegalStateException) {
            missingHostThrew = true
        }
        expect(missingHostThrew).toBe(true)

        val matchedCtrl = SchemaNodeControllerFactory.createFieldController(
            spec = customSpec,
            labelText = "Custom",
            compactInline = false,
            hostForm = form,
            labelTranslator = null,
            customRenderers = mapOf("customKey" to keyRenderer),
            evalContextProvider = { SchemaEvalContext() }
        )
        expect(matchedCtrl.value).toEqual("key-matched")

        // CubicBezier preview factory via bezierPreviewFactories
        var previewBuilt = false
        val bezierCtrl = SchemaNodeControllerFactory.createFieldController(
            spec = CubicBezierFieldSpec("bez", "Bez"),
            labelText = "Bez",
            compactInline = false,
            hostForm = form,
            labelTranslator = null,
            customRenderers = emptyMap(),
            evalContextProvider = { SchemaEvalContext() },
            bezierPreviewFactories = mapOf("bez" to { _, _ ->
                previewBuilt = true
                Label("Preview")
            })
        )
        expect(previewBuilt).toBe(true)
        expect(bezierCtrl.value is List<*>).toBe(true)
    }
}
