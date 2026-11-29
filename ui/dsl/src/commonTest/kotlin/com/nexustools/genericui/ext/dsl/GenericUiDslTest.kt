package com.nexustools.genericui.ext.dsl

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.feedback.Alert
import com.nexustools.genericui.component.feedback.Banner
import com.nexustools.genericui.component.feedback.ProgressBar
import com.nexustools.genericui.component.feedback.Spinner
import com.nexustools.genericui.component.feedback.Toast
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.Slider
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.form.styled.StyledSlider
import com.nexustools.genericui.component.form.styled.StyledTextArea
import com.nexustools.genericui.component.form.styled.StyledTextField
import com.nexustools.genericui.component.htmlcompat.Div
import com.nexustools.genericui.component.htmlcompat.H1
import com.nexustools.genericui.component.htmlcompat.H2
import com.nexustools.genericui.component.htmlcompat.Header
import com.nexustools.genericui.component.htmlcompat.Li
import com.nexustools.genericui.component.htmlcompat.Ol
import com.nexustools.genericui.component.htmlcompat.P
import com.nexustools.genericui.component.htmlcompat.Span
import com.nexustools.genericui.component.htmlcompat.Td
import com.nexustools.genericui.component.htmlcompat.Th
import com.nexustools.genericui.component.htmlcompat.Tr
import com.nexustools.genericui.component.htmlcompat.Ul
import com.nexustools.genericui.component.layout.Column
import com.nexustools.genericui.component.layout.ColumnContainer
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.surface.Card
import com.nexustools.genericui.component.surface.Jumbotron
import com.nexustools.genericui.component.surface.ListGroup
import com.nexustools.genericui.component.surface.ListGroupItem
import com.nexustools.genericui.component.surface.Well
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Heading
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.BootstrapWidth
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.css.CssCursor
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
import com.nexustools.genericui.nativeimpl.system.NotificationManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class SampleCharModel(
    var characterName: String = "Alden",
    var alignment: String = "LN",
    var level: Int = 1
) : MvcModel()
private class SampleCharView(model: SampleCharModel) : MvcView<SampleCharModel>(model, "sample-mvc-view") {
    var onLevelUpClicked: (() -> Unit)? = null

    override fun Container.render() {
        div(classes = "header-section", id = "char-header") {
            h1("${model.characterName} (Lv. ${model.level})", classes = "title")
            p("Alignment: ${model.alignment}", classes = "subtitle")
        }
        columnLayout(classes = "controls-row") {
            column(span = 6) {
                button("Level Up", type = BootstrapType.SUCCESS, onClick = { onLevelUpClicked?.invoke() })
            }
        }
    }
}
private class SampleCharController(
    model: SampleCharModel,
    view: SampleCharView
) : MvcController<SampleCharModel, SampleCharView>(model, view) {
    override fun onAttach() {
        view.onLevelUpClicked = {
            updateModel {
                level += 1
            }
        }
    }
}
private class DslLabelModeFactory(
    override val backendTarget: BackendTarget
) : NativeFactory {
    override val backendName: String = "dsl-label-mode-${backendTarget.name.lowercase()}"
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Headless DSL label test factory")
    override fun createApplication(): ApplicationNativeImpl<*> = unsupported()
    override fun createWindow(): WindowNativeImpl<*> = unsupported()
    override fun createMenuBar(): MenuBarNativeImpl<*> = unsupported()
    override fun createMenu(): MenuNativeImpl<*> = unsupported()
    override fun createMenuItem(checkable: Boolean, radio: Boolean): MenuItemNativeImpl<*> = unsupported()
    override fun createContextMenu(): ContextMenuNativeImpl<*> = unsupported()
    override fun createDockWorkspace(): DockWorkspaceNativeImpl<*> = unsupported()
    override fun createDockArea(): DockAreaNativeImpl<*> = unsupported()
    override fun createDockGroup(): DockGroupNativeImpl<*> = unsupported()
    override fun createDockPanel(): DockPanelNativeImpl<*> = unsupported()
    override fun createDockWindow(): DockWindowNativeImpl<*> = unsupported()
    override fun createToolPalette(): ToolPaletteNativeImpl<*> = unsupported()
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = unsupported()
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = unsupported()
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = unsupported()
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsupported()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = unsupported()
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = unsupported()
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = unsupported()
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = unsupported()
    override fun createDropdown(): DropdownNativeImpl<*> = unsupported()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = unsupported()
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> = unsupported()
    override fun createSelect(): SelectNativeImpl<*> = unsupported()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> = unsupported()
    override fun createRangeSlider(): RangeSliderNativeImpl<*> = unsupported()
    override fun createTab(closable: Boolean): TabNativeImpl<*> = unsupported()
    override fun createTabContainer(): TabContainerNativeImpl<*> = unsupported()
    override fun createNavbar(): NavbarNativeImpl<*> = unsupported()
    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> = unsupported()
    override fun createProgressBar(): ProgressBarNativeImpl<*> = unsupported()
    override fun createSpinner(): SpinnerNativeImpl<*> = unsupported()
    override fun createPopover(): PopoverNativeImpl<*> = unsupported()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = unsupported()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unsupported()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsupported()
    override fun createLazyList(): LazyListNativeImpl<*> = unsupported()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsupported()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsupported()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsupported()
    override fun createSystemTray(): SystemTrayNativeImpl = unsupported()
    override fun createNotificationManager(): NotificationManagerNativeImpl = unsupported()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = object : NetworkMonitorNativeImpl {
        override var isDisposed: Boolean = false
        override fun dispose() { isDisposed = true }
        override fun isOnline(): Boolean = true
        override fun setOnConnectivityChanged(listener: ((Boolean) -> Unit)?) {}
    }
}

@JestSuite
val genericUiDslSuite: JestSuiteNode = jestSuite("GenericUiDslTest") {

    it("testKotlinxHtmlStyleInPlaceBuilderAndMvcFlow") {

        var clickedCount = 0
        var selectedAlignment = "LN"

        val root = buildDiv(classes = "sample-root container", id = "main-page") {
            h1(classes = "page-title") {
                +"Create Your Character"
            }
            p("Select your character's alignment and attributes.", classes = "lead")
            columnLayout(gutter = SpacingScale.S3) {
                column(span = 6, classes = "left-col") {
                    label("Alignment:")
                    select(id = "alignment-select", onSelectionChanged = { selectedAlignment = it }) {
                        option("LG", "Lawful Good")
                        option("LN", "Lawful Neutral", selected = true)
                        option("CG", "Chaotic Good")
                    }
                }
                column(span = 6, classes = "right-col") {
                    button(
                        type = BootstrapType.PRIMARY,
                        size = BootstrapSize.LG,
                        classes = "w-100",
                        onClick = { clickedCount++ }
                    ) {
                        +"Continue"
                    }
                }
            }
            table(classes = "stats-table") {
                thead {
                    tr {
                        th("Stat")
                        th("Score")
                    }
                }
                tbody {
                    tr {
                        td("Strength")
                        td { +"18" }
                    }
                }
            }
        }

        expect(root is Div).toBe(true)
        expect(root.htmlTag).toEqual("div")
        expect(root.id).toEqual("main-page")
        expect(root.children.size).toEqual(4)

        val heading = root.children[0] as Heading
        expect(heading is H1).toBe(true)
        expect(heading.htmlTag).toEqual("h1")
        expect(heading.text).toEqual("Create Your Character")
        expect(heading.level).toEqual(1)

        val paragraph = root.children[1] as Text
        expect(paragraph is P).toBe(true)
        expect(paragraph.htmlTag).toEqual("p")
        expect(paragraph.text).toEqual("Select your character's alignment and attributes.")

        val row = root.children[2] as ColumnContainer
        expect(row.children.size).toEqual(2)
        val leftCol = row.children[0] as Column
        val select = leftCol.children[1] as Select
        expect(select.options.size).toEqual(3)
        expect(select.selectedValue).toEqual("LN")

        val rightCol = row.children[1] as Column
        val btn = rightCol.children[0] as Button
        expect(btn.htmlTag).toEqual("button")
        expect(btn.text).toEqual("Continue")
        btn.onClick?.invoke()
        expect(clickedCount).toEqual(1)
        expect(selectedAlignment == "LN").toBe(true)

        // Verify MVC (Model-View-Controller) lifecycle and automatic view re-render
        val model = SampleCharModel()
        val view = SampleCharView(model)
        val controller = SampleCharController(model, view)
        controller.attach()

        val initialHeader = view.children[0] as Container
        val initialTitle = initialHeader.children[0] as Heading
        expect(initialTitle.text).toEqual("Alden (Lv. 1)")

        view.onLevelUpClicked?.invoke()
        expect(model.level).toEqual(2)
        val updatedHeader = view.children[0] as Container
        val updatedTitle = updatedHeader.children[0] as Heading
        expect(updatedTitle.text).toEqual("Alden (Lv. 2)")

    }


    it("testHtmlCompatAndMdiDslBuilders") {

        val root = buildDiv {
            header {
                h2("Workspace")
                span("v1.0")
            }
            ul {
                li("First")
            }
            ol {
                li("Step 1")
            }
            mdiContainer(showTaskbar = true, id = "mdi-root") {
                mdiWindow(windowId = "win-1", title = "Document 1", width = 500, height = 360) {
                    contentContainer.p("Inside MDI Window")
                }
            }
            lazyGridTree<String>(id = "inspector-tree") {
                showHeaderRow = true
            }
        }

        val header = (root.children[0]).also { expect(it is Header).toBe(true) } as Header
        expect(header.children[0] is H2).toBe(true)
        expect(header.children[1] is Span).toBe(true)
        val ul = (root.children[1]).also { expect(it is Ul).toBe(true) } as Ul
        expect(ul.children[0] is Li).toBe(true)
        val ol = (root.children[2]).also { expect(it is Ol).toBe(true) } as Ol
        expect(ol.children[0] is Li).toBe(true)
        val mdi = root.children[3] as com.nexustools.genericui.component.shell.MdiContainer
        expect(mdi.htmlTag).toEqual("genericui:mdicontainer")
        expect(mdi.windows.size).toEqual(1)
        expect(mdi.windows[0].htmlTag).toEqual("genericui:mdiwindow")
        expect(mdi.windows[0].title).toEqual("Document 1")

        val gridTree = root.children[4] as com.nexustools.genericui.component.lazy.LazyGridTree<*>
        expect(gridTree.htmlTag).toEqual("genericui:lazygridtree")
        expect(gridTree.id).toEqual("inspector-tree")

    }


    it("testDslComponentStyleAndBootstrapIntegration") {

        val root = buildDiv(classes = "user-root") {
            bootstrap {
                display = DisplayMode.FLEX
                padding = SpacingScale.S3
                width = BootstrapWidth.W_100
            }
            style {
                backgroundColor = RgbaColor.fromHex("#0f172a")
                borderRadius = CssCornerRadii.px(8f)
                important {
                    width = CssLength.px(640f)
                }
            }
            button("Apply", classes = "apply-action") {
                bootstrap {
                    type = BootstrapType.DANGER
                    size = BootstrapSize.LG
                    outline = true
                    width = BootstrapWidth.W_50
                }
                style {
                    cursor = CssCursor.POINTER
                    accentColor = RgbaColor.fromHex("#38bdf8")
                }
            }
        }

        expect(root.getClasses()).toEqual(setOf("user-root"))
        expect(root.hasClass("d-flex")).toBe(false)
        expect(root.hasClass("p-3")).toBe(false)
        expect(root.hasClass("w-100")).toBe(false)
        expect(root.bootstrap.display).toEqual(DisplayMode.FLEX)
        expect(root.bootstrap.padding).toEqual(SpacingScale.S3)
        expect(root.bootstrap.width).toEqual(BootstrapWidth.W_100)
        expect(root.style.backgroundColor).toEqual(RgbaColor.fromHex("#0f172a"))
        expect(root.style.width?.value).toEqual(640f)

        val btn = (root.children[0]).also { expect(it is Button).toBe(true) } as Button
        expect(btn.getClasses()).toEqual(setOf("apply-action"))
        expect(btn.hasClass("btn-outline-danger")).toBe(false)
        expect(btn.hasClass("btn-lg")).toBe(false)
        expect(btn.hasClass("w-50")).toBe(false)
        expect(btn.bootstrap.type).toEqual(BootstrapType.DANGER)
        expect(btn.bootstrap.size).toEqual(BootstrapSize.LG)
        expect(btn.bootstrap.outline).toBe(true)
        expect(btn.bootstrap.width).toEqual(BootstrapWidth.W_50)
        expect(btn.style.cursor).toEqual(CssCursor.POINTER)
        expect(btn.style.accentColor).toEqual(RgbaColor.fromHex("#38bdf8"))

    }


    it("testBootstrapTypeParityAcrossNonControlAndControlDslBuilders") {

        val root = buildDiv {
            dropdownButton("Actions", id = "dd-btn")
            progressBar(progress = 0.65f, label = "Loading 65%", id = "pb")
            spinner(growStyle = true, label = "Syncing...", id = "spin")

            alert("Saved", type = BootstrapType.SUCCESS, dismissible = true)
            badge("New", type = BootstrapType.INFO, pill = true)
            card(title = "Summary", type = BootstrapType.PRIMARY) {
                p("Body")
            }
            banner("Heads up", type = BootstrapType.WARNING)
            toast(title = "Done", message = "Uploaded", type = BootstrapType.SUCCESS, autoHideDurationMs = 2500L)
            listGroup(type = BootstrapType.SECONDARY) {
                listGroupItem("Item A", active = true, type = BootstrapType.INFO)
            }
            jumbotron(type = BootstrapType.DARK)
            well(type = BootstrapType.LIGHT)
        }

        val dd = (root.children[0]).also { expect(it is DropdownButton).toBe(true) } as DropdownButton
        expect(dd.label).toEqual("Actions")

        val pb = (root.children[1]).also { expect(it is ProgressBar).toBe(true) } as ProgressBar
        expect(pb.progress).toEqual(0.65f)
        expect(pb.label).toEqual("Loading 65%")

        val spin = (root.children[2]).also { expect(it is Spinner).toBe(true) } as Spinner
        expect(spin.growStyle).toBe(true)
        expect(spin.label).toEqual("Syncing...")

        val alertComp = (root.children[3]).also { expect(it is Alert).toBe(true) } as Alert
        expect(alertComp.bootstrap.type).toEqual(BootstrapType.SUCCESS)

        val badgeComp = (root.children[4]).also { expect(it is Badge).toBe(true) } as Badge
        expect(badgeComp.bootstrap.type).toEqual(BootstrapType.INFO)
        expect(badgeComp.text).toEqual("New")

        val cardComp = (root.children[5]).also { expect(it is Card).toBe(true) } as Card
        expect(cardComp.bootstrap.type).toEqual(BootstrapType.PRIMARY)

        val bannerComp = (root.children[6]).also { expect(it is Banner).toBe(true) } as Banner
        expect(bannerComp.bootstrap.type).toEqual(BootstrapType.WARNING)

        val toastComp = (root.children[7]).also { expect(it is Toast).toBe(true) } as Toast
        expect(toastComp.bootstrap.type).toEqual(BootstrapType.SUCCESS)
        expect(toastComp.autoHideDurationMs).toEqual(2500L)

        val listGroupComp = (root.children[8]).also { expect(it is ListGroup).toBe(true) } as ListGroup
        expect(listGroupComp.bootstrap.type).toEqual(BootstrapType.SECONDARY)
        val itemComp = (listGroupComp.children[0]).also { expect(it is ListGroupItem).toBe(true) } as ListGroupItem
        expect(itemComp.bootstrap.type).toEqual(BootstrapType.INFO)
        expect(itemComp.isActive).toBe(true)

        val jumboComp = (root.children[9]).also { expect(it is Jumbotron).toBe(true) } as Jumbotron
        expect(jumboComp.bootstrap.type).toEqual(BootstrapType.DARK)

        val wellComp = (root.children[10]).also { expect(it is Well).toBe(true) } as Well
        expect(wellComp.bootstrap.type).toEqual(BootstrapType.LIGHT)

    }


    it("testStyledFormBuildersAndLabelTargetDslParameter") {

        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.activeFactory = DslLabelModeFactory(BackendTarget.Windows)
            var styledBtnClicks = 0
            var fieldChangedTo: String? = null
            var areaChangedTo: String? = null
            var sliderChangedTo = 0.0
            var styledSliderChangedTo = 0.0

            lateinit var fieldRef: StyledTextField
            lateinit var areaRef: StyledTextArea
            lateinit var sliderRef: Slider
            lateinit var styledSliderRef: StyledSlider
            lateinit var styledBtnRef: StyledButton
            lateinit var fieldLabel: Label
            lateinit var areaLabel: Label
            lateinit var styledSliderLabel: Label

            val root = buildDiv {
                styledBtnRef = styledButton("Run Action", onClick = { styledBtnClicks++ }) {
                    style.backgroundColor = RgbaColor(12, 24, 36)
                }
                fieldRef = styledTextField(
                    value = "alpha",
                    placeholder = "Token",
                    onValueChanged = { fieldChangedTo = it }
                ) {
                    style.borderColor = RgbaColor(80, 140, 255)
                }
                areaRef = styledTextArea(
                    value = "line1",
                    placeholder = "Body",
                    rows = 5,
                    onValueChanged = { areaChangedTo = it }
                ) {
                    style.borderRadius = CssCornerRadii.px(6f)
                }
                sliderRef = slider(value = 25.0, min = 0.0, max = 100.0, step = 5.0, onValueChanged = { sliderChangedTo = it })
                styledSliderRef = styledSlider(min = 0.0, max = 1.0, value = 0.4, step = 0.1, onValueChanged = { styledSliderChangedTo = it })

                fieldLabel = label("Token", target = fieldRef)
                areaLabel = label("Body", target = areaRef)
                styledSliderLabel = label("Intensity", target = styledSliderRef)
            }

            expect(root.children.size).toEqual(8)
            expect(styledBtnRef.text).toEqual("Run Action")
            expect(styledBtnRef.style.backgroundColor).toEqual(RgbaColor(12, 24, 36))
            styledBtnRef.triggerClick()
            expect(styledBtnClicks).toEqual(1)

            expect(fieldRef.value).toEqual("alpha")
            expect(fieldRef.placeholder).toEqual("Token")
            fieldRef.value = "beta"
            fieldRef.onValueChanged?.invoke("beta")
            expect(fieldChangedTo).toEqual("beta")

            expect(areaRef.rows).toEqual(5)
            areaRef.value = "line2"
            areaRef.onValueChanged?.invoke("line2")
            expect(areaChangedTo).toEqual("line2")

            expect(sliderRef.value).toEqual(25.0)
            sliderRef.dispatchUserValueChange(40.0)
            expect(sliderChangedTo).toEqual(40.0)

            expect(kotlin.math.abs((styledSliderRef.value) - (0.4)) <= (0.001)).toBe(true)
            styledSliderRef.value = 0.7
            styledSliderRef.onValueChanged?.invoke(0.7)
            expect(kotlin.math.abs((styledSliderChangedTo) - (0.7)) <= (0.001)).toBe(true)

            // Non-Web label(target = ...) focuses targets on click without setting HTML "for"
            expect(fieldLabel.target === fieldRef).toBe(true)
            expect(fieldLabel.getAttribute("for")).toBeNull()
            fieldRef.isFocused = false
            fieldLabel.triggerClick()
            expect(fieldRef.isFocused).toBe(true)

            expect(areaLabel.target === areaRef).toBe(true)
            expect(areaLabel.getAttribute("for")).toBeNull()
            areaRef.isFocused = false
            areaLabel.triggerClick()
            expect(areaRef.isFocused).toBe(true)

            expect(styledSliderLabel.target === styledSliderRef).toBe(true)
            expect(styledSliderLabel.getAttribute("for")).toBeNull()
            styledSliderRef.isFocused = false
            styledSliderLabel.triggerClick()
            expect(styledSliderRef.isFocused).toBe(true)

            // Web backend: label(target = ...) assigns DOM id & HTML "for"
            GenericUI.activeFactory = DslLabelModeFactory(BackendTarget.Web)
            val webRoot = buildDiv {
                val plainField = textField(value = "hi")
                val styledInput = styledTextField(placeholder = "Styled")
                label("Plain", target = plainField)
                label("Styled", target = styledInput)
            }
            val plainCtrl = (webRoot.children[0]).also { expect(it is TextField).toBe(true) } as TextField
            val styledCtrl = (webRoot.children[1]).also { expect(it is StyledTextField).toBe(true) } as StyledTextField
            val webPlainLbl = (webRoot.children[2]).also { expect(it is Label).toBe(true) } as Label
            val webStyledLbl = (webRoot.children[3]).also { expect(it is Label).toBe(true) } as Label
            expect(plainCtrl.id.isNullOrBlank()).toBe(false)
            expect(styledCtrl.id.isNullOrBlank()).toBe(false)
            expect(webPlainLbl.getAttribute("for")).toEqual(plainCtrl.id)
            expect(webStyledLbl.getAttribute("for")).toEqual(styledCtrl.id)
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }
}
