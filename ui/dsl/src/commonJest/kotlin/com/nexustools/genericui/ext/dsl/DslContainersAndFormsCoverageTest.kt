package com.nexustools.genericui.ext.dsl

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.ButtonGroup
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.action.IconButton
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.content.ImageView
import com.nexustools.genericui.component.feedback.Alert
import com.nexustools.genericui.component.feedback.Banner
import com.nexustools.genericui.component.feedback.ProgressBar
import com.nexustools.genericui.component.feedback.Spinner
import com.nexustools.genericui.component.feedback.Toast
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.CompoundUnitInput
import com.nexustools.genericui.component.form.FormGroup
import com.nexustools.genericui.component.form.NumberField
import com.nexustools.genericui.component.form.PasswordField
import com.nexustools.genericui.component.form.RadioButton
import com.nexustools.genericui.component.form.RadioGroup
import com.nexustools.genericui.component.form.RangeSlider
import com.nexustools.genericui.component.form.SearchField
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.form.Slider
import com.nexustools.genericui.component.form.Switch
import com.nexustools.genericui.component.form.TextArea
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.form.styled.StyledSlider
import com.nexustools.genericui.component.form.styled.StyledTextArea
import com.nexustools.genericui.component.form.styled.StyledTextField
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.htmlcompat.A
import com.nexustools.genericui.component.htmlcompat.Br
import com.nexustools.genericui.component.htmlcompat.Li
import com.nexustools.genericui.component.htmlcompat.Td
import com.nexustools.genericui.component.htmlcompat.Th
import com.nexustools.genericui.component.layout.AdaptiveCardContainer
import com.nexustools.genericui.component.layout.AdaptiveCardMode
import com.nexustools.genericui.component.layout.BentoGridItemSpec
import com.nexustools.genericui.component.layout.Column
import com.nexustools.genericui.component.layout.ColumnContainer
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.FlexBox
import com.nexustools.genericui.component.layout.HybridFoldMode
import com.nexustools.genericui.component.layout.HybridFullscreenPolicy
import com.nexustools.genericui.component.layout.HybridTabPlacement
import com.nexustools.genericui.component.layout.Spacer
import com.nexustools.genericui.component.navigation.Navbar
import com.nexustools.genericui.component.navigation.StepScrollView
import com.nexustools.genericui.component.shell.MdiContainer
import com.nexustools.genericui.component.surface.Card
import com.nexustools.genericui.component.surface.CollapsiblePanel
import com.nexustools.genericui.component.surface.ListGroupItem
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Blockquote
import com.nexustools.genericui.component.typography.CodeBlock
import com.nexustools.genericui.component.typography.Heading
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.component.typography.MarkdownView
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class CoverageSampleFragment : Fragment()

@JestSuite
val dslContainersAndFormsCoverageSuite: JestSuiteNode = jestSuite("DslContainersAndFormsCoverageTest") {

    it("covers DslActionAndFormBuilders RgbaColor helpers option defaults standalone radioButton and callbacks") {
        // RgbaColor factory functions in com.nexustools.genericui.ext.dsl
        val cDefault = com.nexustools.genericui.ext.dsl.RgbaColor(10, 20, 30)
        val cDouble = com.nexustools.genericui.ext.dsl.RgbaColor(10, 20, 30, 0.5)
        val cFloat = com.nexustools.genericui.ext.dsl.RgbaColor(10, 20, 30, 0.25f)
        val cInt = com.nexustools.genericui.ext.dsl.RgbaColor(10, 20, 30, 128)
        expect(cDefault.a).toEqual(255)
        expect(cDouble.r).toEqual(10)
        expect(cFloat.g).toEqual(20)
        expect(cInt.a).toEqual(128)

        var btnClicks = 0
        var styledBtnClicks = 0
        var iconBtnClicks = 0
        var textChanges = 0
        var styledTextChanges = 0
        var passwordChanges = 0
        var areaChanges = 0
        var styledAreaChanges = 0
        var searchChanges = 0
        var selectChanges = 0
        var checkChanges = 0
        var switchChanges = 0
        var radioGroupChanges = 0
        var sliderChanges = 0
        var styledSliderChanges = 0

        val root = buildDiv {
            // Default parameter calls (no callbacks, no tooltip, no classes/id)
            button()
            styledButton()
            iconButton("ic_default")
            buttonGroup()
            dropdownButton()
            textInput()
            textField()
            input()
            styledTextField()
            passwordInput()
            passwordField()
            numberInput()
            numberField()
            textArea()
            styledTextArea()
            searchInput()
            searchField()
            select()
            checkBox()
            switch()
            radioGroup()
            slider()
            styledSlider()
            rangeSlider()
            compoundUnitInput()
            formGroup()
            inputGroup()

            // Standalone radioButton outside RadioGroup (exercises else branch of `this is RadioGroup`)
            radioButton("standalone-default")
            radioButton(
                optionValue = "standalone-blank",
                label = "Standalone Blank",
                checked = true,
                classes = "   ",
                id = "   "
            )
            radioButton(
                optionValue = "standalone-full",
                label = "Standalone Full",
                checked = false,
                classes = "rb-cls",
                id = "rb-full"
            )

            // Populated calls with explicit options, blank/non-blank attributes, and callbacks
            button(
                text = "Save",
                icon = "ic_save",
                tooltipText = "Save changes",
                type = BootstrapType.SUCCESS,
                size = BootstrapSize.LG,
                outline = true,
                classes = "btn-custom",
                id = "btn-save",
                onClick = { btnClicks++ }
            )
            styledButton(
                text = "Deploy",
                icon = "ic_deploy",
                tooltipText = "Deploy build",
                type = BootstrapType.PRIMARY,
                size = BootstrapSize.SM,
                outline = true,
                classes = "sbtn-custom",
                id = "sbtn-deploy",
                onClick = { styledBtnClicks++ }
            )
            iconButton(
                icon = "ic_edit",
                tooltipText = "Edit",
                type = BootstrapType.INFO,
                size = BootstrapSize.MD,
                classes = "ibtn-cls",
                id = "ibtn-edit",
                onClick = { iconBtnClicks++ }
            )
            buttonGroup(orientation = Orientation.VERTICAL, classes = "bg-v", id = "bg-1") {
                button("One")
                button("Two")
            }
            dropdownButton(label = "Menu", classes = "dd-cls", id = "dd-menu")
            textInput(value = "init", placeholder = "Enter", classes = "ti-cls", id = "ti-1", onValueChanged = { textChanges++ })
            textField(value = "tf", placeholder = "TF", classes = "tf-cls", id = "tf-1", onValueChanged = { textChanges++ })
            input(value = "inp", placeholder = "Inp", classes = "inp-cls", id = "inp-1", onValueChanged = { textChanges++ })
            styledTextField(
                value = "stf",
                placeholder = "STF",
                multilineMode = true,
                passwordMode = true,
                label = "Secret",
                classes = "stf-cls",
                id = "stf-1",
                onValueChanged = { styledTextChanges++ }
            )
            passwordInput(value = "pw1", placeholder = "PW", classes = "pw-cls", id = "pw-1", onValueChanged = { passwordChanges++ })
            passwordField(value = "pw2", placeholder = "PW2", classes = "pwf-cls", id = "pwf-1", onValueChanged = { passwordChanges++ })
            numberInput(numericValue = 5.0, minValue = 0.0, maxValue = 10.0, step = 0.5, classes = "ni-cls", id = "ni-1")
            numberField(numericValue = 8.0, minValue = 1.0, maxValue = 20.0, step = 1.0, classes = "nf-cls", id = "nf-1")
            textArea(value = "ta", placeholder = "TA", rows = 6, classes = "ta-cls", id = "ta-1", onValueChanged = { areaChanges++ })
            styledTextArea(value = "sta", placeholder = "STA", rows = 3, label = "Notes", classes = "sta-cls", id = "sta-1", onValueChanged = { styledAreaChanges++ })
            searchInput(query = "abc", placeholder = "Find", classes = "si-cls", id = "si-1", onValueChanged = { searchChanges++ })
            searchField(query = "xyz", placeholder = "Lookup", classes = "sf-cls", id = "sf-1", onValueChanged = { searchChanges++ })
            select(
                options = listOf(SelectOption("a", "Alpha"), SelectOption("b", "Beta")),
                selectedValue = "b",
                classes = "sel-cls",
                id = "sel-1",
                onSelectionChanged = { selectChanges++ }
            ) {
                // Exercises option$default with omitted label & selected
                option("c")
                option("d", "Delta", selected = true)
            }
            checkBox(label = "Agree", checked = true, classes = "cb-cls", id = "cb-1", onCheckedChanged = { checkChanges++ })
            switch(label = "Enabled", checked = true, classes = "sw-cls", id = "sw-1", onCheckedChanged = { switchChanges++ })
            radioGroup(selectedValue = "r2", classes = "rg-cls", id = "rg-1", onSelectionChanged = { radioGroupChanges++ }) {
                radioButton("r1", "First")
                radioButton("r2", "Second", classes = "r2-cls", id = "rb-2")
            }
            slider(value = 30.0, min = 10.0, max = 90.0, step = 5.0, classes = "sl-cls", id = "sl-1", onValueChanged = { sliderChanges++ })
            styledSlider(min = 0.0, max = 10.0, value = 4.0, step = 1.0, classes = "ssl-cls", id = "ssl-1", onValueChanged = { styledSliderChanges++ })
            rangeSlider(minValue = 20.0, maxValue = 80.0, min = 0.0, max = 100.0, step = 5.0, classes = "rs-cls", id = "rs-1")
            compoundUnitInput(primaryUnitSuffix = "lb", secondaryUnitSuffix = "oz", subdivisionsPerPrimary = 16.0, minTotal = 0.0, maxTotal = 500.0, classes = "cu-cls", id = "cu-1")
            formGroup(labelText = "Username", helpText = "Required", classes = "fg-cls", id = "fg-1") {
                textInput(placeholder = "user")
            }
            inputGroup(classes = "ig-cls", id = "ig-1") {
                span("@")
                textInput(placeholder = "handle")
            }
        }

        // Verify standalone radioButtons
        val standaloneDefault = root.children[27] as RadioButton
        expect(standaloneDefault.optionValue).toEqual("standalone-default")
        expect(standaloneDefault.label).toEqual("standalone-default")
        expect(standaloneDefault.isChecked).toBe(false)

        val standaloneBlank = root.children[28] as RadioButton
        expect(standaloneBlank.isChecked).toBe(true)
        expect(standaloneBlank.id).toBeNull()

        val standaloneFull = root.children[29] as RadioButton
        expect(standaloneFull.id).toEqual("rb-full")
        expect(standaloneFull.hasClass("rb-cls")).toBe(true)

        // Verify explicit widgets and fire callbacks
        val saveBtn = root.children[30] as Button
        expect(saveBtn.tooltipText).toEqual("Save changes")
        saveBtn.onClick?.invoke()
        expect(btnClicks).toEqual(1)

        val deployBtn = root.children[31] as StyledButton
        expect(deployBtn.tooltipText).toEqual("Deploy build")
        deployBtn.onClick?.invoke()
        expect(styledBtnClicks).toEqual(1)

        val editBtn = root.children[32] as IconButton
        expect(editBtn.tooltipText).toEqual("Edit")
        editBtn.onClick?.invoke()
        expect(iconBtnClicks).toEqual(1)

        val bg = root.children[33] as ButtonGroup
        expect(bg.children.size).toEqual(2)

        val dd = root.children[34] as DropdownButton
        expect(dd.label).toEqual("Menu")

        (root.children[35] as TextField).onValueChanged?.invoke("u1")
        (root.children[36] as TextField).onValueChanged?.invoke("u2")
        (root.children[37] as TextField).onValueChanged?.invoke("u3")
        expect(textChanges).toEqual(3)

        val stf = root.children[38] as StyledTextField
        expect(stf.htmlTag).toEqual("textarea")
        expect(stf.label).toEqual("Secret")
        expect(stf.value).toEqual("stf")
        stf.onValueChanged?.invoke("s")
        expect(styledTextChanges).toEqual(1)

        (root.children[39] as PasswordField).onValueChanged?.invoke("p1")
        (root.children[40] as PasswordField).onValueChanged?.invoke("p2")
        expect(passwordChanges).toEqual(2)

        expect((root.children[41] as NumberField).numericValue).toEqual(5.0)
        expect((root.children[42] as NumberField).numericValue).toEqual(8.0)

        (root.children[43] as TextArea).onValueChanged?.invoke("a1")
        expect(areaChanges).toEqual(1)
        (root.children[44] as StyledTextArea).onValueChanged?.invoke("a2")
        expect(styledAreaChanges).toEqual(1)

        (root.children[45] as SearchField).onValueChanged?.invoke("q1")
        (root.children[46] as SearchField).onValueChanged?.invoke("q2")
        expect(searchChanges).toEqual(2)

        val sel = root.children[47] as Select
        expect(sel.options.size).toEqual(4)
        expect(sel.options[2].label).toEqual("c")
        expect(sel.selectedValue).toEqual("d")
        sel.onSelectionChanged?.invoke("a")
        expect(selectChanges).toEqual(1)

        (root.children[48] as CheckBox).onCheckedChanged?.invoke(false)
        expect(checkChanges).toEqual(1)
        (root.children[49] as Switch).onCheckedChanged?.invoke(false)
        expect(switchChanges).toEqual(1)

        val rg = root.children[50] as RadioGroup
        expect(rg.buttons.size).toEqual(2)
        expect(rg.selectedValue).toEqual("r2")
        expect(radioGroupChanges >= 1).toBe(true)

        (root.children[51] as Slider).onValueChanged?.invoke(50.0)
        expect(sliderChanges).toEqual(1)
        (root.children[52] as StyledSlider).onValueChanged?.invoke(5.0)
        expect(styledSliderChanges).toEqual(1)

        val rs = root.children[53] as RangeSlider
        expect(rs.value).toEqual(20.0)
        expect(rs.upperValue).toEqual(80.0)

        val cu = root.children[54] as CompoundUnitInput
        expect(cu.subdivisionsPerPrimary).toEqual(16.0)
        expect(cu.primaryUnitLabel.text).toEqual("lb")
        expect(cu.secondaryUnitLabel.text).toEqual("oz")

        val fg = root.children[55] as FormGroup
        expect(fg.helpLabel?.text).toEqual("Required")
    }

    it("covers DslContainerBuilders defaults blank classes/id flexBox combinations and br overloads") {
        // Default top-level builders
        val defaultDiv = buildDiv()
        expect(defaultDiv.children.isEmpty()).toBe(true)
        val blankAttrDiv = buildDiv(classes = "   ", id = "   ")
        expect(blankAttrDiv.id).toBeNull()

        val defaultCnt = buildContainer()
        expect(defaultCnt.componentClassPrefix).toEqual("container")
        expect(defaultCnt.hasClass("container")).toBe(false)
        val nullClassesCnt = buildContainer(classes = null, id = "   ")
        expect(nullClassesCnt.componentClassPrefix).toEqual("container")
        expect(nullClassesCnt.hasClass("container")).toBe(false)
        expect(nullClassesCnt.id).toBeNull()

        val root = buildContainer(classes = "root", id = "cnt-root") {
            div()
            container()
            section()
            header()
            footer()
            main()
            nav()
            article()
            aside()
            form()
            fieldset()
            figure()
            details()
            box()
            columnLayout()
            column()
            hstack()
            vstack()
            flexBox()
            flexBox(direction = FlexDirection.ROW_REVERSE, justify = JustifyContent.BETWEEN, align = null)
            flexBox(direction = FlexDirection.COLUMN_REVERSE, justify = null, align = AlignItems.STRETCH)
            flexBox(direction = FlexDirection.COLUMN, justify = JustifyContent.AROUND, align = AlignItems.BASELINE, classes = "fb-cls", id = "fb-id")
            scrollView()
            stepScrollView()
            stepScrollView(wrapAround = false, stepHeightPx = 44, classes = "ssv-cls", id = "ssv-id")
            hr()
            divider()
            spacer()
            spacer(widthPx = 24, heightPx = 32, classes = "sp-cls", id = "sp-id")
            br()
            br(heightPx = 18)
            br(heightPx = 24, classes = "   ")
            br(heightPx = 14, classes = "custom-br")
            table {
                thead { tr { th(); th("Col", classes = "th-c", id = "th-id") } }
                tbody { tr { td(); td("Cell", classes = "td-c", id = "td-id") } }
                tfoot { tr { td("Foot") } }
            }
            columnLayout(
                gutter = SpacingScale.S2,
                gutterX = SpacingScale.S1,
                gutterY = SpacingScale.S3,
                rowCols = 2,
                rowColsSm = 2,
                rowColsMd = 3,
                rowColsLg = 4,
                rowColsXl = 4,
                rowColsXxl = 6,
                classes = "row-cls",
                id = "row-id"
            ) {
                column(
                    classes = "col-cls",
                    span = 4,
                    autoWidth = false,
                    sm = 12,
                    md = 6,
                    lg = 4,
                    xl = 3,
                    xxl = 2,
                    offset = 1,
                    order = 2,
                    id = "col-full"
                )
            }
        }

        val fbBoth = root.children[21] as FlexBox
        expect(fbBoth.bootstrap.justifyContent).toEqual(JustifyContent.AROUND)
        expect(fbBoth.bootstrap.alignItems).toEqual(AlignItems.BASELINE)
        expect(fbBoth.id).toEqual("fb-id")

        val stepCustom = root.children[24] as StepScrollView
        expect(stepCustom.wrapAround).toBe(false)
        expect(stepCustom.stepHeightPx).toEqual(44)
        expect(stepCustom.id).toEqual("ssv-id")

        val spacerCustom = root.children[28] as Spacer
        expect(spacerCustom.id).toEqual("sp-id")

        val defaultBr = root.children[29] as Br
        expect(defaultBr.spacerHeightPx).toEqual(8)
        val customBr = root.children[32] as Br
        expect(customBr.spacerHeightPx).toEqual(14)
        expect(customBr.hasClass("custom-br")).toBe(true)

        val rowFull = root.children[34] as ColumnContainer
        expect(rowFull.id).toEqual("row-id")
        val colFull = rowFull.children[0] as Column
        expect(colFull.id).toEqual("col-full")

        // Verify build(clearFirst = false/true) and component(...) mounting
        val rebuildHost = buildDiv {
            component(Container("div", "custom-child"), classes = "   ", id = "   ")
            component(Container("div", "named-child"), classes = "extra-cls", id = "named-id")
        }
        expect(rebuildHost.children.size).toEqual(2)
        rebuildHost.build(clearFirst = false) {
            p("Kept")
        }
        expect(rebuildHost.children.size).toEqual(3)
        rebuildHost.build(clearFirst = true) {
            p("Replaced")
        }
        expect(rebuildHost.children.size).toEqual(1)
    }

    it("covers DslContentAndSurfaceBuilders DslTypographyBuilders DslLazyBuilders DslMdiBuilders and HybridLayoutDsl") {
        var linkClicks = 0
        val targetInput = buildDiv().textInput()

        val root = buildDiv {
            // Content & Surface defaults + explicit
            card()
            card(title = "Details", type = BootstrapType.DARK, classes = "card-cls", id = "card-id")
            collapsiblePanel()
            collapsiblePanel(title = "Advanced", expanded = false, classes = "cp-cls", id = "cp-id")
            ul { li(); li("A", active = true, classes = "li-cls", id = "li-id") }
            ol { li("1") }
            listGroup()
            listGroup(type = BootstrapType.INFO, classes = "lg-cls", id = "lg-id") {
                listGroupItem()
                listGroupItem(text = "Active", active = true, type = BootstrapType.SUCCESS, classes = "lgi-cls", id = "lgi-id")
            }
            img()
            img(src = "a.png", alt = "Alt A", objectFit = ObjectFit.COVER, classes = "img-cls", id = "img-id")
            imageView()
            imageView(src = "b.png", alt = "Alt B", objectFit = ObjectFit.FILL, classes = "iv-cls", id = "iv-id")
            dataTable()
            masterDetailStepSelect()
            horizontalCarouselSelector()
            navbar()
            navbar(brandTitle = "App", classes = "nav-cls", id = "nav-id")
            alert()
            banner()
            toast()
            jumbotron()
            well()
            progressBar()
            spinner()
            spinner(growStyle = false, label = null, classes = "spn-cls", id = "spn-id")

            // Typography defaults + explicit
            heading()
            h1(); h2(); h3(); h4(); h5(); h6()
            p(); paragraph()
            span(); label(); label("Target", target = targetInput)
            sup(); sub(); small(); strong(); b(); em(); i()
            a()
            a(text = "Click", href = "#top", classes = "a-cls", id = "a-id", onClick = { linkClicks++ })
            figcaption(); summary()
            badge()
            badge(text = "99+", type = BootstrapType.DANGER, pill = true, classes = "bd-cls", id = "bd-id")
            codeBlock()
            codeBlock(code = "println(1)", languageHint = "kotlin", classes = "cb-cls", id = "cb-id")
            pre(); code()
            blockquote()
            blockquote(quote = "To be", footerCitation = "Shakespeare", classes = "bq-cls", id = "bq-id")
            markdownView()
            markdownView(markdown = "**Bold**", classes = "md-cls", id = "md-id")

            // Lazy builders defaults + explicit
            lazyList()
            lazyGrid()
            lazyGridTree<String>()
            treeView<String>()

            // MDI builders defaults + explicit
            mdiContainer()
            mdiContainer(showWindowToolbar = false, showTaskbar = false, classes = "mdi-c", id = "mdi-id") {
                mdiWindow("w-def")
                mdiWindow(
                    windowId = "w-custom",
                    title = "Custom",
                    category = "TOOLS",
                    iconName = "ic_tool",
                    x = 10,
                    y = 20,
                    width = 640,
                    height = 480,
                    closable = false,
                    minimizable = false,
                    maximizable = false,
                    resizable = false,
                    classes = "   "
                )
                mdiFragmentWindow("wf-def", CoverageSampleFragment())
                mdiFragmentWindow(
                    windowId = "wf-custom",
                    fragment = CoverageSampleFragment(),
                    title = "Frag",
                    category = "DOCS",
                    iconName = "ic_doc",
                    x = 15,
                    y = 25,
                    width = 500,
                    height = 400,
                    closable = false,
                    minimizable = false,
                    maximizable = false,
                    resizable = false,
                    classes = "   "
                )
            }

            // Hybrid layout builders defaults + explicit + blank classes
            adaptiveCardContainer()
            adaptiveCardContainer(
                cardTitle = "Login",
                cardSubtitle = "Credentials",
                cardMode = AdaptiveCardMode.ALWAYS_CARD,
                cardMaxWidthPx = 400,
                cardBreakpointDp = 700f,
                outerPadding = SpacingScale.S2,
                cardPadding = SpacingScale.S4,
                classes = "ac-cls",
                id = "ac-id"
            )
            hybridColumnLayout()
            hybridColumnLayout(
                foldMode = HybridFoldMode.COLLAPSE_ALL_COLUMNS_TO_TABS,
                tabPlacement = HybridTabPlacement.BOTTOM_NAV,
                fullscreenPolicy = HybridFullscreenPolicy.MANUAL_ONLY,
                classes = "hc-cls",
                id = "hc-id"
            ) {
                column("c-def")
                column(
                    id = "c-full",
                    title = "Full",
                    weight = 2f,
                    colSm = 12,
                    colMd = 6,
                    colLg = 4,
                    colXl = 3,
                    icon = "ic_col",
                    compactHeightPx = 220,
                    compactAspectRatio = 1.5f,
                    scrollableInColumnMode = true,
                    scrollableInSingleMode = true,
                    classes = "   "
                )
            }
            hybridSplitNavigationLayout()
            hybridSplitNavigationLayout(inColumnMode = true, classes = "hsn-cls", id = "hsn-id") {
                section("s-def", "Def")
                section("s-blank", "Blank", icon = "ic_s", badge = "3", classes = "   ")
            }
            collapsibleBottomDockLayout()
            collapsibleBottomDockLayout(classes = "cbd-cls", id = "cbd-id") {
                mainContent(classes = "   ") {}
                dockContent(classes = "   ") {}
            }
            responsiveMasterDetailLayout()
            responsiveMasterDetailLayout(classes = "rmd-cls", id = "rmd-id") {
                masterPane(classes = "   ") {}
                detailPane(classes = "   ") {}
                inspectorPane(classes = "   ") {}
            }
            adaptiveNavigationScaffold()
            adaptiveNavigationScaffold(classes = "ans-cls", id = "ans-id") {
                destination("d-def", "Home")
                destination("d-blank", "Settings", icon = "ic_set", badge = "1", classes = "   ")
            }
            responsiveBentoGridLayout()
            responsiveBentoGridLayout(gapPx = 20, classes = "rbg-cls", id = "rbg-id") {
                bentoCard("b-def")
                bentoCard(
                    id = "b-full",
                    title = "Bento",
                    colXs = 12,
                    colSm = 6,
                    colMd = 4,
                    colLg = 3,
                    colXl = 2,
                    rowSpan = 2,
                    minHeightPx = 160,
                    classes = "   "
                )
                bentoCard(BentoGridItemSpec("b-spec", "Spec"), classes = "   ")
            }
        }

        // Standalone buildLazyGridTree defaults & blank classes/id
        val defTree = buildLazyGridTree<String>()
        expect(defTree.id).toBeNull()
        val blankTree = buildLazyGridTree<String>(classes = "   ", id = "   ")
        expect(blankTree.id).toBeNull()

        // Spot check assertions on mounted children
        val cardCustom = root.children[1] as Card
        expect(cardCustom.id).toEqual("card-id")
        val cpCustom = root.children[3] as CollapsiblePanel
        expect(cpCustom.isExpanded).toBe(false)
        val imgCustom = root.children[9] as ImageView
        expect(imgCustom.fallbackText).toEqual("Alt A")
        val ivCustom = root.children[11] as ImageView
        expect(ivCustom.fallbackText).toEqual("Alt B")
        val navCustom = root.children[16] as Navbar
        expect(navCustom.brandTitle).toEqual("App")
        val spnCustom = root.children[24] as Spinner
        expect(spnCustom.label).toBeNull()

        val linkWithClick = root.children.filterIsInstance<A>().first { it.id == "a-id" }
        linkWithClick.onClick?.invoke()
        expect(linkClicks).toEqual(1)

        val badgeCustom = root.children.filterIsInstance<Badge>().first { it.id == "bd-id" }
        expect(badgeCustom.text).toEqual("99+")

        val codeCustom = root.children.filterIsInstance<CodeBlock>().first { it.id == "cb-id" }
        expect(codeCustom.languageHint).toEqual("kotlin")

        val bqCustom = root.children.filterIsInstance<Blockquote>().first { it.id == "bq-id" }
        expect(bqCustom.footerCitation).toEqual("Shakespeare")

        val mdCustom = root.children.filterIsInstance<MarkdownView>().first { it.id == "md-id" }
        expect(mdCustom.markdown).toEqual("**Bold**")

        val mdiCustom = root.children.filterIsInstance<MdiContainer>().first { it.id == "mdi-id" }
        expect(mdiCustom.windows.size).toEqual(4)
        expect(mdiCustom.windows[1].isClosable).toBe(false)
        expect(mdiCustom.windows[1].isMinimizable).toBe(false)
        expect(mdiCustom.windows[1].isMaximizable).toBe(false)
        expect(mdiCustom.windows[1].isResizable).toBe(false)

        val acCustom = root.children.filterIsInstance<AdaptiveCardContainer>().first { it.id == "ac-id" }
        expect(acCustom.cardTitle).toEqual("Login")
        expect(acCustom.cardMaxWidthPx).toEqual(400)
    }
}
