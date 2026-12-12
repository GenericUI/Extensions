package com.nexustools.genericui.ext.schema

import com.nexustools.genericui.component.system.PreferenceStore
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.BooleanFieldSpec
import com.nexustools.knode.schema.ColorFieldSpec
import com.nexustools.knode.schema.CompoundNumberFieldSpec
import com.nexustools.knode.schema.CubicBezierFieldSpec
import com.nexustools.knode.schema.DoubleFieldSpec
import com.nexustools.knode.schema.IntFieldSpec
import com.nexustools.knode.schema.ObjectListFieldSpec
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.OrderedMultiSelectFieldSpec
import com.nexustools.knode.schema.SchemaAsyncGroupSpec
import com.nexustools.knode.schema.SchemaAsyncResult
import com.nexustools.knode.schema.SchemaCondition
import com.nexustools.knode.schema.SchemaConstraintTarget
import com.nexustools.knode.schema.SchemaEvalContext
import com.nexustools.knode.schema.SchemaGroupSpec
import com.nexustools.knode.schema.SchemaJsonCodec
import com.nexustools.knode.schema.SchemaNode
import com.nexustools.knode.schema.SchemaOption
import com.nexustools.knode.schema.SchemaReactiveRule
import com.nexustools.knode.schema.SchemaSectionSpec
import com.nexustools.knode.schema.SchemaSeparatorSpec
import com.nexustools.knode.schema.SchemaValidator
import com.nexustools.knode.schema.SelectFieldSpec
import com.nexustools.knode.schema.StringFieldSpec

@JestSuite
val schemaControllersCoverageSuite: JestSuiteNode = jestSuite("SchemaControllersCoverageTest") {

    it("SchemaGroupController supports collapsible, bordered, flat modes, dirty tracking, save, reset, and validation") {
        val schema = ObjectSchema(
            id = "grp_test",
            title = "Group Test",
            nodes = listOf(
                SchemaGroupSpec(
                    key = "collapsibleGrp",
                    label = "Collapsible",
                    description = "Desc",
                    collapsible = true,
                    defaultExpanded = true,
                    children = listOf(StringFieldSpec("host", "Host", defaultValue = "localhost", required = true))
                ),
                SchemaGroupSpec(
                    key = "borderedGrp",
                    label = "Bordered",
                    bordered = true,
                    children = listOf(IntFieldSpec("port", "Port", defaultValue = 8080, min = 1, max = 65535))
                ),
                SchemaGroupSpec(
                    key = "flatGrp",
                    label = "Flat",
                    collapsible = false,
                    bordered = false,
                    children = listOf(BooleanFieldSpec("tls", "TLS", defaultValue = false))
                )
            )
        )

        val form = SchemaForm(schema, layoutMode = SchemaLayoutMode.STACKED)
        val cCtrl = form.findField("collapsibleGrp")!!
        val bCtrl = form.findField("borderedGrp")!!
        val fCtrl = form.findField("flatGrp")!!

        expect(form.isChanged).toBe(false)
        cCtrl.value = mapOf("host" to "api.example.com")
        expect(cCtrl.isChanged).toBe(true)
        expect(form.isChanged).toBe(true)
        expect(cCtrl.stringValue.contains("api.example.com")).toBe(true)

        form.save()
        expect(cCtrl.isChanged).toBe(false)
        cCtrl.value = mapOf("host" to "")
        expect(form.validate()).toBe(false)
        cCtrl.reset()
        expect(cCtrl.isChanged).toBe(false)
        expect(form.validate()).toBe(true)

        bCtrl.value = mapOf("port" to 9000)
        bCtrl.resetToDefault()
        expect((bCtrl.value as Map<*, *>)["port"]).toBe(8080)

        fCtrl.isEnabled = false
        expect(fCtrl.isEnabled).toBe(false)
        fCtrl.isEnabled = true
        expect(fCtrl.isEnabled).toBe(true)
    }

    it("SchemaAsyncGroupController handles pending data, async resolution, and failure alerts") {
        var callback: ((List<SchemaNode>) -> Unit)? = null
        val schema = ObjectSchema(
            id = "async_grp",
            title = "Async",
            nodes = listOf(
                SchemaAsyncGroupSpec(
                    key = "remote",
                    label = "Remote",
                    description = "Async section",
                    loadingText = "Loading...",
                    loader = {
                        SchemaAsyncResult.async { accept, _ -> callback = accept }
                    }
                ),
                SchemaAsyncGroupSpec(
                    key = "failed",
                    label = "Failed",
                    collapsible = true,
                    loader = {
                        SchemaAsyncResult.failed(IllegalStateException("Network error"))
                    }
                )
            )
        )

        val form = SchemaForm(schema)
        val remoteCtrl = form.findField("remote")!!
        remoteCtrl.setDataValue(mapOf("token" to "abc"), markAsSaved = false)

        // Resolve async loader
        callback?.invoke(listOf(StringFieldSpec("token", "Token", defaultValue = "")))
        val resolvedMap = remoteCtrl.value as Map<*, *>
        expect(resolvedMap["token"]).toBe("abc")
        expect(remoteCtrl.isChanged).toBe(true)
        remoteCtrl.save()
        expect(remoteCtrl.isChanged).toBe(false)

        val failedCtrl = form.findField("failed")!!
        expect(remoteCtrl.validate(SchemaEvalContext(emptyMap()))).toBe(true)
        expect(failedCtrl.validate(SchemaEvalContext(emptyMap()))).toBe(false)
    }

    it("covers all scalar, compound, bezier, color, select, and list field controllers plus SchemaForm layouts and banners") {
        val schema = ObjectSchema(
            id = "all_fields",
            title = "All Fields",
            description = "Every field controller",
            sections = listOf(
                SchemaSectionSpec("s1", "Basics"),
                SchemaSectionSpec("s2", "Advanced")
            ),
            nodes = listOf(
                StringFieldSpec(
                    key = "str",
                    label = "String",
                    defaultValue = "hi",
                    maxLength = 10,
                    validators = listOf(SchemaValidator.MinLength(2)),
                    sectionId = "s1"
                ),
                IntFieldSpec("num", "Int", defaultValue = 5, min = 1, max = 10, sectionId = "s1"),
                DoubleFieldSpec("dbl", "Double", defaultValue = 2.5, min = 0.0, max = 5.0, sectionId = "s1"),
                BooleanFieldSpec("flag", "Flag", defaultValue = true, sectionId = "s1"),
                ColorFieldSpec("clr", "Color", defaultValue = "#112233", sectionId = "s1"),
                CompoundNumberFieldSpec("len", "Length", unitLabels = listOf("m", "cm"), radices = listOf(100.0, 1.0), defaultValue = 150.0, sectionId = "s2"),
                CubicBezierFieldSpec("curve", "Curve", sectionId = "s2"),
                SelectFieldSpec("mode", "Mode", defaultValue = "a", staticOptions = listOf(SchemaOption("a", "A"), SchemaOption("b", "B")), sectionId = "s2"),
                OrderedMultiSelectFieldSpec("tags", "Tags", staticOptions = listOf(SchemaOption("x", "X"), SchemaOption("y", "Y")), sectionId = "s2"),
                ObjectListFieldSpec(
                    key = "items",
                    label = "Items",
                    itemSchema = ObjectSchema(
                        id = "item",
                        title = "Item",
                        nodes = listOf(StringFieldSpec("name", defaultValue = "item"))
                    ),
                    sectionId = "s2"
                )
            )
        )

        val tabbed = SchemaForm(schema, layoutMode = SchemaLayoutMode.TABBED, showHeader = true)
        expect(tabbed.tabContainer).toBeNotNull()

        val grid = SchemaForm(schema, layoutMode = SchemaLayoutMode.RESPONSIVE_GRID)
        val changes = mutableListOf<String>()
        grid.onChange { key, _ -> changes.add(key) }

        grid.setBannerMessage("Saved", BootstrapType.SUCCESS)
        expect(grid.bannerAlert.isVisible).toBe(true)
        grid.setError("Oops")
        expect(grid.bannerAlert.isVisible).toBe(true)
        grid.hideBannerMessage()
        expect(grid.bannerAlert.isVisible).toBe(false)

        grid.findField("str")!!.value = "x" // violates MinLength(2)
        expect(grid.validate()).toBe(false)
        grid.findField("str")!!.value = "valid"
        expect(grid.validate()).toBe(true)
        expect(changes.contains("str")).toBe(true)

        val json = SchemaJsonCodec.toJson(grid.getData())
        expect(json.contains("\"str\"")).toBe(true)

        val sepSchema = ObjectSchema(
            id = "sep_schema",
            title = "Sep Schema",
            nodes = listOf(
                BooleanFieldSpec("toggle", "Toggle", defaultValue = true),
                SchemaSeparatorSpec(
                    key = "sep_vis",
                    label = "Divider",
                    description = "Sep desc",
                    showLine = true,
                    visibleWhen = SchemaCondition.IsTrue("toggle")
                )
            ),
            reactiveRules = listOf(
                SchemaReactiveRule(
                    targetPath = "sep_vis",
                    targetConstraint = SchemaConstraintTarget.LABEL,
                    sourcePaths = listOf("toggle"),
                    syncEvaluator = { c -> if (c.getBoolean("toggle") == true) "On" else "Off" }
                )
            )
        )
        val sepForm = SchemaExtension.createForm(sepSchema)
        val sepCtrl = sepForm.findField("sep_vis")
        expect(sepCtrl?.rootComponent?.isVisible).toBe(true)
        sepForm.updateValues(mapOf("toggle" to false))
        expect(sepCtrl?.rootComponent?.isVisible).toBe(false)
        expect(sepCtrl?.labelComponent?.text).toBe("Off")

        val store = PreferenceStore("schema_controllers_cov_pref_test")
        SchemaPreferenceCodec.saveTo(store, "prefs", sepSchema, mapOf("toggle" to false), perFieldKeys = true)
        val loaded = SchemaPreferenceCodec.loadFrom(store, "prefs", sepSchema)
        expect(loaded["toggle"]).toBe(false)
    }
}
