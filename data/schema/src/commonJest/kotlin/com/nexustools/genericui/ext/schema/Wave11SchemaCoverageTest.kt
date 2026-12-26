package com.nexustools.genericui.ext.schema

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.dialog.FileBrowserCallback
import com.nexustools.genericui.component.dialog.FileBrowserRequest
import com.nexustools.genericui.component.dialog.SelectedFile
import com.nexustools.genericui.component.form.NumberField
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.system.PreferenceStore
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.dialog.FileBrowserMode
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.nativeimpl.action.DropdownNativeImpl
import com.nexustools.genericui.nativeimpl.action.StyledButtonNativeImpl
import com.nexustools.genericui.nativeimpl.content.ImageNativeImpl
import com.nexustools.genericui.nativeimpl.content.TableNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.DialogWindowNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockAreaNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockGroupNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockPanelNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockWindowNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockWorkspaceNativeImpl
import com.nexustools.genericui.nativeimpl.dock.ToolPaletteNativeImpl
import com.nexustools.genericui.nativeimpl.document.BookContainerNativeImpl
import com.nexustools.genericui.nativeimpl.feedback.ProgressBarNativeImpl
import com.nexustools.genericui.nativeimpl.feedback.SpinnerNativeImpl
import com.nexustools.genericui.nativeimpl.form.CheckboxNativeImpl
import com.nexustools.genericui.nativeimpl.form.RangeSliderNativeImpl
import com.nexustools.genericui.nativeimpl.form.SelectNativeImpl
import com.nexustools.genericui.nativeimpl.form.StyledTextInputNativeImpl
import com.nexustools.genericui.nativeimpl.form.TextInputNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.DividerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ScrollViewNativeImpl
import com.nexustools.genericui.nativeimpl.layout.StyledContainerNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.LazyGridNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.LazyListNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.TreeViewNativeImpl
import com.nexustools.genericui.nativeimpl.navigation.BottomNavigationBarNativeImpl
import com.nexustools.genericui.nativeimpl.navigation.NavbarNativeImpl
import com.nexustools.genericui.nativeimpl.overlay.PopoverNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ContextMenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuBarNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuItemNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.BooleanFieldSpec
import com.nexustools.knode.schema.CompoundNumberFieldSpec
import com.nexustools.knode.schema.CubicBezierFieldSpec
import com.nexustools.knode.schema.DoubleFieldSpec
import com.nexustools.knode.schema.ObjectListFieldSpec
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.OrderedMultiSelectFieldSpec
import com.nexustools.knode.schema.PolymorphicRowListFieldSpec
import com.nexustools.knode.schema.SchemaAsyncGroupSpec
import com.nexustools.knode.schema.SchemaAsyncResult
import com.nexustools.knode.schema.SchemaConstraintTarget
import com.nexustools.knode.schema.SchemaEvalContext
import com.nexustools.knode.schema.SchemaFileFilter
import com.nexustools.knode.schema.SchemaFilterValue
import com.nexustools.knode.schema.SchemaGroupSpec
import com.nexustools.knode.schema.SchemaIndexedGroupSpec
import com.nexustools.knode.schema.SchemaNode
import com.nexustools.knode.schema.SchemaOption
import com.nexustools.knode.schema.SchemaReactiveRule
import com.nexustools.knode.schema.SchemaRowVariantSpec
import com.nexustools.knode.schema.SchemaSeparatorSpec
import com.nexustools.knode.schema.SchemaWidgetHint
import com.nexustools.knode.schema.SelectFieldSpec
import com.nexustools.knode.schema.StringFieldSpec

private fun w11CollectTree(root: AbstractComponent): List<AbstractComponent> {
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

private class W11DummyFieldController(
    override val errorLabel: Label?
) : SchemaFieldController() {
    override val key: String = "dummy"
    override val spec: SchemaNode = StringFieldSpec("dummy", "Dummy")
    override val rootComponent: AbstractComponent = VStack(SpacingScale.S1)
    override val labelHeaderContainer: HStack = HStack(SpacingScale.S1)
    override val labelComponent: Label = Label("Dummy")
    override var value: Any? = ""
    override var savedValue: Any? = ""
    override fun setValueAndSaved(value: Any?) {
        this.value = value
        this.savedValue = value
    }
    override fun save() { savedValue = value }
    override fun reset() { value = savedValue }
    override fun resetToDefault() { value = "" }
    override fun validate(context: SchemaEvalContext): Boolean = true
    override fun applyConstraint(target: SchemaConstraintTarget, constraintValue: Any?) {}
    override fun onChange(listener: (Any?) -> Unit): Disposable = object : Disposable {
        override var isDisposed: Boolean = false
        override fun dispose() { isDisposed = true }
    }
    fun pushErrors(errors: List<String>) {
        setValidationErrors(errors)
    }
}

private class W11FileBrowserFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Swing
    private fun unsup(): Nothing = throw UnsupportedOperationException()
    override fun createApplication(): ApplicationNativeImpl<*> = unsup()
    override fun createWindow(): WindowNativeImpl<*> = unsup()
    override fun createMenuBar(): MenuBarNativeImpl<*> = unsup()
    override fun createMenu(): MenuNativeImpl<*> = unsup()
    override fun createMenuItem(checkable: Boolean, radio: Boolean): MenuItemNativeImpl<*> = unsup()
    override fun createContextMenu(): ContextMenuNativeImpl<*> = unsup()
    override fun createDockWorkspace(): DockWorkspaceNativeImpl<*> = unsup()
    override fun createDockArea(): DockAreaNativeImpl<*> = unsup()
    override fun createDockGroup(): DockGroupNativeImpl<*> = unsup()
    override fun createDockPanel(): DockPanelNativeImpl<*> = unsup()
    override fun createDockWindow(): DockWindowNativeImpl<*> = unsup()
    override fun createToolPalette(): ToolPaletteNativeImpl<*> = unsup()
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = unsup()
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = unsup()
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = unsup()
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsup()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsup()
    override fun createDivider(): DividerNativeImpl<*> = unsup()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = unsup()
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsup()
    override fun createImage(): ImageNativeImpl<*> = unsup()
    override fun createTable(): TableNativeImpl<*> = unsup()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = unsup()
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = unsup()
    override fun createDropdown(): DropdownNativeImpl<*> = unsup()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = unsup()
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> = unsup()
    override fun createSelect(editable: Boolean): SelectNativeImpl<*> = unsup()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> = unsup()
    override fun createRangeSlider(): RangeSliderNativeImpl<*> = unsup()
    override fun createTab(closable: Boolean): TabNativeImpl<*> = unsup()
    override fun createTabContainer(): TabContainerNativeImpl<*> = unsup()
    override fun createNavbar(): NavbarNativeImpl<*> = unsup()
    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> = unsup()
    override fun createProgressBar(): ProgressBarNativeImpl<*> = unsup()
    override fun createSpinner(): SpinnerNativeImpl<*> = unsup()
    override fun createPopover(): PopoverNativeImpl<*> = unsup()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = unsup()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = object : FileBrowserDialogNativeImpl {
        override var isDisposed: Boolean = false
        override fun dispose() { isDisposed = true }
        override fun showFileBrowser(
            parentWindow: WindowNativeImpl<*>?,
            request: FileBrowserRequest,
            callback: FileBrowserCallback
        ) {
            val path = if (request.mode == FileBrowserMode.SELECT_FOLDER) "/tmp/picked_dir" else "/tmp/picked_file.txt"
            callback.onFilesSelected(listOf(SelectedFile("picked", path)))
        }
    }
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsup()
    override fun createLazyList(): LazyListNativeImpl<*> = unsup()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsup()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsup()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsup()
    override fun createSystemTray(): SystemTrayNativeImpl = unsup()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = unsup()
}

@JestSuite
val wave11SchemaCoverageSuite: JestSuiteNode = jestSuite("Wave11SchemaCoverageTest") {

    it("covers SchemaFieldController base methods, StringSchemaFieldController browse dialogs, and SchemaBaseFieldController ENABLED/Map deepCopy", timeoutMs = 15_000L) {
        val dummyNullErr = W11DummyFieldController(null)
        expect(dummyNullErr.descriptionLabel).toBeNull()
        expect(dummyNullErr.validate()).toBe(true)
        dummyNullErr.pushErrors(listOf("e1"))

        val errLbl = Label("")
        val dummyWithErr = W11DummyFieldController(errLbl)
        dummyWithErr.pushErrors(listOf("bad1", "bad2"))
        expect(errLbl.isVisible).toBe(true)
        expect(errLbl.text).toEqual("bad1 bad2")
        dummyWithErr.pushErrors(emptyList())
        expect(errLbl.isVisible).toBe(false)

        val schema = ObjectSchema(
            id = "w11_base_str",
            title = "W11 Base",
            nodes = listOf(
                BooleanFieldSpec("gate", "Gate", defaultValue = true),
                StringFieldSpec(
                    key = "file",
                    label = "File",
                    defaultValue = "",
                    widgetHint = SchemaWidgetHint.FILE_PATH,
                    fileFilters = listOf(SchemaFileFilter("Images", listOf("png", "jpg")))
                ),
                StringFieldSpec(
                    key = "folder",
                    label = "Folder",
                    defaultValue = "",
                    widgetHint = SchemaWidgetHint.FOLDER_PATH
                ),
                ObjectListFieldSpec(
                    key = "nestedMaps",
                    label = "Nested Maps",
                    maxItems = 1,
                    defaultValue = listOf(mapOf("inner" to mapOf("k" to "v"))),
                    itemSchema = ObjectSchema(
                        id = "nested_item",
                        title = "Nested",
                        nodes = listOf(StringFieldSpec("inner", defaultValue = "v"))
                    )
                ),
                SchemaSeparatorSpec("sep", "Sep")
            ),
            reactiveRules = listOf(
                SchemaReactiveRule(
                    targetPath = "file",
                    targetConstraint = SchemaConstraintTarget.ENABLED,
                    sourcePaths = listOf("gate"),
                    syncEvaluator = { c -> c.getBoolean("gate") ?: true }
                )
            )
        )

        val form = SchemaForm(schema)
        form.setBannerMessage("Default info banner")
        expect(form.bannerAlert.isVisible).toBe(true)

        // ENABLED reactive rule
        form.findField("gate")?.value = false
        expect(form.findField("file")?.isEnabled).toBe(false)
        form.findField("gate")?.value = true
        expect(form.findField("file")?.isEnabled).toBe(true)

        // applySpecificConstraint default no-op on BooleanSchemaFieldController
        form.findField("gate")?.applyConstraint(SchemaConstraintTarget.OPTIONS, emptyList<String>())

        // Browse button clicks for FILE_PATH and FOLDER_PATH via temporary FileBrowserFactory
        val prevFactory = GenericUI.activeFactory
        GenericUI.activeFactory = W11FileBrowserFactory()
        try {
            val fileCtrl = form.findField("file") as StringSchemaFieldController
            w11CollectTree(fileCtrl.rootComponent).filterIsInstance<Button>().first().triggerClick()
            expect(fileCtrl.value).toEqual("/tmp/picked_file.txt")

            val folderCtrl = form.findField("folder") as StringSchemaFieldController
            w11CollectTree(folderCtrl.rootComponent).filterIsInstance<Button>().first().triggerClick()
            expect(folderCtrl.value).toEqual("/tmp/picked_dir")
        } finally {
            GenericUI.activeFactory = prevFactory
        }

        // ObjectList maxItems & disabled rebuildItems
        val listCtrl = form.findField("nestedMaps") as ObjectListSchemaFieldController
        listCtrl.value = listOf(mapOf("inner" to "a"), mapOf("inner" to "b"))
        expect(listCtrl.validate()).toBe(true)
        listCtrl.isEnabled = false
        listCtrl.value = listOf(mapOf("inner" to "c"))

        // SchemaForm setData default markAsSaved=true (with separator) & findField bracket/no-split branches
        form.setData(mapOf("file" to "/x"))
        expect(form.findField("file")?.isChanged).toBe(false)
        expect(form.findField("nestedMaps[0].inner")).toBeNotNull()
        expect(form.findField("nonexistent")).toBeNull()
    }

    it("covers PolymorphicRowList, OrderedMultiSelect, SchemaGroup, SchemaIndexedGroup, SchemaAsyncGroup, Double, CompoundNumber, CubicBezier, Select, Registry, and PreferenceCodec", timeoutMs = 15_000L) {
        var asyncResolve: ((List<SchemaNode>) -> Unit)? = null
        val schema = ObjectSchema(
            id = "w11_controllers",
            title = "W11 Controllers",
            nodes = listOf(
                StringFieldSpec("parentRefSrc", "Parent Src", defaultValue = "p1"),
                PolymorphicRowListFieldSpec(
                    key = "poly",
                    label = "Poly",
                    maxRows = 1,
                    includeVariantIdInRow = true,
                    defaultValue = listOf(listOf("v1")),
                    variants = listOf(
                        SchemaRowVariantSpec(
                            id = "v1",
                            label = "Var 1",
                            slotFields = listOf(StringFieldSpec("s1", "S1", defaultValue = "def"))
                        ),
                        SchemaRowVariantSpec(
                            id = "v2",
                            label = "Var 2",
                            slotFields = listOf(StringFieldSpec("s2", "S2", defaultValue = "def2"))
                        )
                    )
                ),
                OrderedMultiSelectFieldSpec(
                    key = "multiDup",
                    label = "Multi Dup",
                    allowDuplicates = true,
                    staticOptions = listOf(SchemaOption("optA", "Option A")),
                    queryFilterRefs = mapOf("q" to SchemaFilterValue.FieldRef(".parentRefSrc"))
                ),
                SchemaGroupSpec(
                    key = "grp",
                    label = "Group",
                    children = listOf(StringFieldSpec("sub", "Sub", defaultValue = "init", required = true))
                ),
                SchemaIndexedGroupSpec(
                    key = "idxGrp",
                    label = "Indexed",
                    count = 2,
                    children = listOf(StringFieldSpec("item", "Item", defaultValue = "x"))
                ),
                SchemaAsyncGroupSpec(
                    key = "asyncGrp",
                    label = "Async",
                    loader = { SchemaAsyncResult.async { ok, _ -> asyncResolve = ok } }
                ),
                DoubleFieldSpec(
                    key = "plainDbl",
                    label = "Plain Double",
                    defaultValue = 1.0,
                    widgetHint = SchemaWidgetHint.AUTO
                ),
                CompoundNumberFieldSpec(
                    key = "clampedLen",
                    label = "Clamped Length",
                    unitLabels = listOf("m", "cm"),
                    radices = listOf(100.0, 1.0),
                    min = 10.0,
                    max = 500.0,
                    defaultValue = 100.0
                ),
                CompoundNumberFieldSpec(
                    key = "tupleVec",
                    label = "Tuple Vec",
                    unitLabels = listOf("x", "y"),
                    radices = listOf(1.0, 1.0),
                    tupleMode = true,
                    defaultValue = listOf(1.0, 2.0)
                ),
                CubicBezierFieldSpec("bez", "Bezier")
            )
        )

        val form = SchemaForm(schema)

        // PolymorphicRowList: missing cell padded & slotCtrl.onChange & maxRows capping & unknown variant skipped
        val polyCtrl = form.findField("poly") as PolymorphicRowListSchemaFieldController
        val slotInputs = w11CollectTree(polyCtrl.rowsContainer).filterIsInstance<TextField>()
        expect(slotInputs.size).toBe(1)
        slotInputs.first().value = "edited-cell"
        slotInputs.first().onValueChanged?.invoke("edited-cell")
        polyCtrl.value = listOf(listOf("v1", "a"), listOf("v2", "b"))
        expect(polyCtrl.validate()).toBe(true)
        polyCtrl.value = listOf(listOf("unknown_variant", "x"))

        // OrderedMultiSelect direct constructor with default deferInitialOptionsLoad=false, allowDuplicates, picker fallback
        val directMulti = OrderedMultiSelectSchemaFieldController(
            multiSpec = OrderedMultiSelectFieldSpec(
                key = "dm",
                label = "DM",
                allowDuplicates = true,
                staticOptions = listOf(SchemaOption("k1", "K1"))
            ),
            initialLabel = "DM",
            compactInline = false,
            initialContext = SchemaEvalContext()
        )
        directMulti.pickerSelect.selectedValue = ""
        directMulti.addButton.triggerClick()
        directMulti.pickerSelect.selectedValue = ""
        directMulti.addButton.triggerClick()
        expect((directMulti.value as List<*>).size).toBe(2)
        directMulti.applyConstraint(SchemaConstraintTarget.OPTIONS, emptyList<SchemaOption>())
        directMulti.pickerSelect.selectedValue = ""
        directMulti.addButton.triggerClick() // hits ?: return when availablePickerOptions() is empty

        // SchemaGroupController direct constructor with default onMounted=null, errorLabel, onChange, validate
        val grpCtrl = form.findField("grp") as SchemaGroupController
        expect(grpCtrl.errorLabel).toBeNull()
        var grpEvents = 0
        grpCtrl.onChange { grpEvents++ }
        form.findField("grp.sub")?.value = "changed"
        expect(grpEvents >= 1).toBe(true)
        expect(grpCtrl.validate(SchemaEvalContext())).toBe(true)
        val directGrp = SchemaGroupController(
            groupSpec = SchemaGroupSpec("dg", "DG", children = listOf(StringFieldSpec("a", defaultValue = "1"))),
            initialLabel = "DG",
            labelTranslator = null,
            customRenderers = emptyMap(),
            evalContextProvider = { SchemaEvalContext() }
        )
        expect(directGrp.key).toEqual("dg")

        // SchemaIndexedGroupController errorLabel, disabled slot creation, onChange
        val idxCtrl = form.findField("idxGrp") as SchemaIndexedGroupController
        expect(idxCtrl.errorLabel).toBeNull()
        var idxEvents = 0
        idxCtrl.onChange { idxEvents++ }
        idxCtrl.isEnabled = false
        idxCtrl.indexSelect.onSelectionChanged?.invoke("1")
        idxCtrl.isEnabled = true
        form.findField("idxGrp[0].item")?.value = "updated-item"
        idxCtrl.value = listOf(mapOf("item" to "z0"), mapOf("item" to "z1"))
        expect(idxEvents >= 2).toBe(true)

        // SchemaAsyncGroupController direct constructor with default onMounted=null, errorLabel, onChange, setValue
        val asyncCtrl = form.findField("asyncGrp") as SchemaAsyncGroupController
        expect(asyncCtrl.errorLabel).toBeNull()
        var asyncEvents = 0
        asyncCtrl.onChange { asyncEvents++ }
        asyncResolve?.invoke(listOf(StringFieldSpec("tok", "Tok", defaultValue = "t0")))
        form.findField("asyncGrp.tok")?.value = "t1"
        asyncCtrl.value = mapOf("tok" to "t2")
        expect(asyncEvents >= 2).toBe(true)
        val directAsync = SchemaAsyncGroupController(
            asyncSpec = SchemaAsyncGroupSpec("da", "DA", loader = { SchemaAsyncResult.resolved(emptyList()) }),
            initialLabel = "DA",
            labelTranslator = null,
            customRenderers = emptyMap(),
            evalContextProvider = { SchemaEvalContext() },
            onAsyncResolvedCallback = {}
        )
        expect(directAsync.key).toEqual("da")

        // DoubleSchemaFieldController plain AUTO widget & value setter
        val dblCtrl = form.findField("plainDbl") as DoubleSchemaFieldController
        dblCtrl.value = 3.25
        expect(dblCtrl.value).toBe(3.25)

        // CompoundNumberSchemaFieldController clamping in recomputeFromSlotFields & tuple value setter
        val lenCtrl = form.findField("clampedLen") as CompoundNumberSchemaFieldController
        val lenInputs = w11CollectTree(lenCtrl.rootComponent).filterIsInstance<NumberField>()
        lenInputs.first().value = "-10"
        lenInputs.first().onValueChanged?.invoke("-10")
        expect(lenCtrl.value).toBe(10.0)
        lenInputs.first().value = "600"
        lenInputs.first().onValueChanged?.invoke("600")
        expect(lenCtrl.value).toBe(500.0)
        val vecCtrl = form.findField("tupleVec") as CompoundNumberSchemaFieldController
        vecCtrl.value = listOf(3.0, 4.0)
        expect(vecCtrl.value).toEqual(listOf(3.0, 4.0))

        // CubicBezierSchemaFieldController default previewFactory=null & validation
        val directBez = CubicBezierSchemaFieldController(CubicBezierFieldSpec("b", "B"), "B", false)
        directBez.value = listOf(-0.5f, 0f, 1.5f, 1f)
        expect(directBez.validate()).toBe(true)

        // SelectSchemaFieldController default deferInitialOptionsLoad=false & LABEL constraint
        val directSel = SelectSchemaFieldController(
            selectSpec = SelectFieldSpec("s", "S", defaultValue = "a", staticOptions = listOf(SchemaOption("a", "A"))),
            initialLabel = "S",
            compactInline = false,
            initialContext = SchemaEvalContext()
        )
        directSel.applyConstraint(SchemaConstraintTarget.LABEL, "Renamed Select")
        expect(directSel.labelComponent.text).toEqual("Renamed Select")

        // SchemaUiRendererRegistry.coerceOptionsList Collection/Array/else branches
        expect(SchemaUiRendererRegistry.coerceOptionsList(linkedSetOf("x", "y"))?.size).toBe(2)
        expect(SchemaUiRendererRegistry.coerceOptionsList(arrayOf("p", "q"))?.size).toBe(2)
        expect(SchemaUiRendererRegistry.coerceOptionsList("single")).toBeNull()

        // SchemaPreferenceCodec.saveTo with default perFieldKeys = false
        val prefStore = PreferenceStore("wave11_schema_pref_store")
        val simpleSchema = ObjectSchema("s", "S", nodes = listOf(BooleanFieldSpec("flag", defaultValue = true)))
        SchemaPreferenceCodec.saveTo(prefStore, "cfg", simpleSchema, mapOf("flag" to false))
        expect(SchemaPreferenceCodec.loadFrom(prefStore, "cfg", simpleSchema)["flag"]).toBe(false)
    }
}
