package com.nexustools.genericui.ext.dsl

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.ButtonGroup
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.action.IconButton
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.content.HorizontalCarouselSelector
import com.nexustools.genericui.component.content.ImageView
import com.nexustools.genericui.component.content.MasterDetailStepSelect
import com.nexustools.genericui.component.content.Table
import com.nexustools.genericui.component.document.BookContainer
import com.nexustools.genericui.component.feedback.Alert
import com.nexustools.genericui.component.feedback.Banner
import com.nexustools.genericui.component.feedback.ProgressBar
import com.nexustools.genericui.component.feedback.Spinner
import com.nexustools.genericui.component.feedback.Toast
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.CompoundUnitInput
import com.nexustools.genericui.component.form.FormGroup
import com.nexustools.genericui.component.form.InputGroup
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
import com.nexustools.genericui.component.htmlcompat.Article
import com.nexustools.genericui.component.htmlcompat.Aside
import com.nexustools.genericui.component.htmlcompat.B
import com.nexustools.genericui.component.htmlcompat.Code
import com.nexustools.genericui.component.htmlcompat.Details
import com.nexustools.genericui.component.htmlcompat.Div
import com.nexustools.genericui.component.htmlcompat.Em
import com.nexustools.genericui.component.htmlcompat.Fieldset
import com.nexustools.genericui.component.htmlcompat.Figcaption
import com.nexustools.genericui.component.htmlcompat.Figure
import com.nexustools.genericui.component.htmlcompat.Footer
import com.nexustools.genericui.component.htmlcompat.Form
import com.nexustools.genericui.component.htmlcompat.H1
import com.nexustools.genericui.component.htmlcompat.H2
import com.nexustools.genericui.component.htmlcompat.H3
import com.nexustools.genericui.component.htmlcompat.H4
import com.nexustools.genericui.component.htmlcompat.H5
import com.nexustools.genericui.component.htmlcompat.H6
import com.nexustools.genericui.component.htmlcompat.Header
import com.nexustools.genericui.component.htmlcompat.Hr
import com.nexustools.genericui.component.htmlcompat.I
import com.nexustools.genericui.component.htmlcompat.Li
import com.nexustools.genericui.component.htmlcompat.Main
import com.nexustools.genericui.component.htmlcompat.Ol
import com.nexustools.genericui.component.htmlcompat.P
import com.nexustools.genericui.component.htmlcompat.Pre
import com.nexustools.genericui.component.htmlcompat.Section
import com.nexustools.genericui.component.htmlcompat.Small
import com.nexustools.genericui.component.htmlcompat.Span
import com.nexustools.genericui.component.htmlcompat.Strong
import com.nexustools.genericui.component.htmlcompat.Sub
import com.nexustools.genericui.component.htmlcompat.Summary
import com.nexustools.genericui.component.htmlcompat.Sup
import com.nexustools.genericui.component.htmlcompat.Tbody
import com.nexustools.genericui.component.htmlcompat.Td
import com.nexustools.genericui.component.htmlcompat.Tfoot
import com.nexustools.genericui.component.htmlcompat.Th
import com.nexustools.genericui.component.htmlcompat.Thead
import com.nexustools.genericui.component.htmlcompat.Tr
import com.nexustools.genericui.component.htmlcompat.Ul
import com.nexustools.genericui.component.layout.AdaptiveCardContainer
import com.nexustools.genericui.component.layout.AdaptiveCardMode
import com.nexustools.genericui.component.layout.AdaptiveNavigationScaffold
import com.nexustools.genericui.component.layout.BentoGridItemSpec
import com.nexustools.genericui.component.layout.Box
import com.nexustools.genericui.component.layout.CollapsibleBottomDockContainer
import com.nexustools.genericui.component.layout.Column
import com.nexustools.genericui.component.layout.ColumnContainer
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.FlexBox
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.HybridColumnContainer
import com.nexustools.genericui.component.layout.HybridFoldMode
import com.nexustools.genericui.component.layout.HybridFullscreenPolicy
import com.nexustools.genericui.component.layout.HybridSplitNavigationContainer
import com.nexustools.genericui.component.layout.HybridTabPlacement
import com.nexustools.genericui.component.layout.ResponsiveBentoGridContainer
import com.nexustools.genericui.component.layout.ResponsiveMasterDetailContainer
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.Spacer
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.lazy.LazyGrid
import com.nexustools.genericui.component.lazy.LazyGridTree
import com.nexustools.genericui.component.lazy.LazyGridTreeColumn
import com.nexustools.genericui.component.lazy.LazyList
import com.nexustools.genericui.component.lazy.TreeView
import com.nexustools.genericui.component.navigation.Navbar
import com.nexustools.genericui.component.navigation.StepScrollView
import com.nexustools.genericui.component.shell.MdiContainer
import com.nexustools.genericui.component.surface.Card
import com.nexustools.genericui.component.surface.CollapsiblePanel
import com.nexustools.genericui.component.surface.Jumbotron
import com.nexustools.genericui.component.surface.ListGroup
import com.nexustools.genericui.component.surface.ListGroupItem
import com.nexustools.genericui.component.surface.Well
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Blockquote
import com.nexustools.genericui.component.typography.CodeBlock
import com.nexustools.genericui.component.typography.Heading
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.component.typography.MarkdownView
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.BootstrapWidth
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.document.PrintPageOrientation
import com.nexustools.genericui.enums.document.PrintPageSize
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssProperty
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave8SampleFragment : Fragment()

private class Wave8PlainState(var label: String = "init")

private class Wave8StateView(model: Wave8PlainState) : MvcView<Wave8PlainState>(model, "w8-mvc") {
    var renderCalls = 0
    override fun Container.render() {
        renderCalls++
        p(model.label)
    }
}

private class Wave8StateController(
    model: Wave8PlainState,
    view: Wave8StateView
) : MvcController<Wave8PlainState, Wave8StateView>(model, view)

@JestSuite
val wave8UiDslCoverageSuite: JestSuiteNode = jestSuite("Wave8UiDslCoverageTest") {

    it("covers all DslContainerBuilders and DslTypographyBuilders with explicit classes, id, and inner configuration") {
        val blankContainer = buildContainer(classes = "   ", id = "   ")
        expect(blankContainer.id).toBeNull()

        val root = buildDiv(classes = "w8-root", id = "w8-root-id") {
            div(classes = "d-c", id = "d-id") { p("d", classes = "p-c", id = "p-id") }
            container(classes = "c-c", id = "c-id") { paragraph("para", classes = "pa-c", id = "pa-id") }
            section(classes = "s-c", id = "s-id") { span("sp", classes = "sp-c", id = "sp-id") }
            header(classes = "h-c", id = "h-id") {
                heading(level = 3, text = "H3", classes = "hd-c", id = "hd-id")
                h1("1", classes = "h1-c", id = "h1-id")
                h2("2", classes = "h2-c", id = "h2-id")
                h3("3", classes = "h3-c", id = "h3-id")
                h4("4", classes = "h4-c", id = "h4-id")
                h5("5", classes = "h5-c", id = "h5-id")
                h6("6", classes = "h6-c", id = "h6-id")
            }
            footer(classes = "f-c", id = "f-id") {
                sup("sup", classes = "sup-c", id = "sup-id")
                sub("sub", classes = "sub-c", id = "sub-id")
                small("sm", classes = "sm-c", id = "sm-id")
                strong("st", classes = "st-c", id = "st-id")
                b("b", classes = "b-c", id = "b-id")
                em("em", classes = "em-c", id = "em-id")
                i("i", classes = "i-c", id = "i-id")
            }
            main(classes = "m-c", id = "m-id") {
                article(classes = "art-c", id = "art-id") {
                    blockquote(quote = "Q", footerCitation = null, classes = "bq-null", id = "bq-null-id")
                    blockquote(quote = "Q2", footerCitation = "Author", classes = "bq-c", id = "bq-id")
                    codeBlock(code = "x=1", languageHint = "kt", classes = "cb-c", id = "cb-id")
                    pre(code = "pre", classes = "pre-c", id = "pre-id")
                    code(code = "code", classes = "code-c", id = "code-id")
                    markdownView(markdown = "# Title", classes = "md-c", id = "md-id")
                    badge(text = "Tag", type = BootstrapType.WARNING, pill = true, classes = "bd-c", id = "bd-id")
                    a(text = "NoClick", href = "#none", classes = "a-null", id = "a-null-id", onClick = null)
                }
                aside(classes = "as-c", id = "as-id") {
                    label("NoTarget", classes = "lbl-c", id = "lbl-id", target = null)
                }
            }
            nav(classes = "nav-c", id = "nav-id")
            form(classes = "frm-c", id = "frm-id") {
                fieldset(classes = "fs-c", id = "fs-id") {
                    val tf = textInput(value = "val", id = "lbl-target")
                    label("For Target", target = tf, classes = "lbl-t-c", id = "lbl-t-id")
                }
            }
            figure(classes = "fig-c", id = "fig-id") {
                figcaption("Cap", classes = "fc-c", id = "fc-id")
            }
            details(classes = "det-c", id = "det-id") {
                summary("Sum", classes = "sum-c", id = "sum-id")
            }
            box(classes = "box-c", id = "box-id")
            columnLayout(classes = "cl-c", id = "cl-id") {
                column(classes = "col-auto-c", autoWidth = true, id = "col-auto-id") {
                    p("Auto")
                }
            }
            hstack(classes = "hs-c", id = "hs-id")
            vstack(classes = "vs-c", id = "vs-id")
            flexBox(direction = FlexDirection.ROW, justify = JustifyContent.START, align = AlignItems.CENTER, classes = "fb-c", id = "fb-id")
            scrollView(classes = "sv-c", id = "sv-id")
            stepScrollView(wrapAround = true, stepHeightPx = 60, classes = "ssv-c", id = "ssv-id")
            hr(classes = "hr-c", id = "hr-id")
            divider(classes = "divd-c", id = "divd-id")
            spacer(widthPx = 12, heightPx = 16, classes = "spc-c", id = "spc-id")
            br(heightPx = 10, classes = "br-c")
            table(classes = "tbl-c", id = "tbl-id") {
                thead(classes = "th-grp", id = "thead-id") {
                    tr(classes = "tr-h", id = "tr-h-id") {
                        th(text = "", classes = "th-empty", id = "th-e-id") { +"Empty" }
                        th(text = "Name", classes = "th-full", id = "th-f-id")
                    }
                }
                tbody(classes = "tb-grp", id = "tbody-id") {
                    tr(classes = "tr-b", id = "tr-b-id") {
                        td(text = "", classes = "td-empty", id = "td-e-id") { +"Cell" }
                        td(text = "Alice", classes = "td-full", id = "td-f-id")
                    }
                }
                tfoot(classes = "tf-grp", id = "tfoot-id") {
                    tr(classes = "tr-f", id = "tr-f-id") {
                        td(text = "Total", classes = "td-foot", id = "td-foot-id")
                    }
                }
            }
        }

        expect(root.id).toEqual("w8-root-id")
        expect((root.children[0] as Div).id).toEqual("d-id")
        expect((root.children[1] as Container).id).toEqual("c-id")
        expect((root.children[2] as Section).id).toEqual("s-id")
        val hdr = root.children[3] as Header
        expect(hdr.id).toEqual("h-id")
        expect((hdr.children[0] as Heading).level).toEqual(3)
        expect((hdr.children[1] as H1).id).toEqual("h1-id")
        expect((hdr.children[2] as H2).id).toEqual("h2-id")
        expect((hdr.children[3] as H3).id).toEqual("h3-id")
        expect((hdr.children[4] as H4).id).toEqual("h4-id")
        expect((hdr.children[5] as H5).id).toEqual("h5-id")
        expect((hdr.children[6] as H6).id).toEqual("h6-id")

        val ftr = root.children[4] as Footer
        expect((ftr.children[0] as Sup).id).toEqual("sup-id")
        expect((ftr.children[1] as Sub).id).toEqual("sub-id")
        expect((ftr.children[2] as Small).id).toEqual("sm-id")
        expect((ftr.children[3] as Strong).id).toEqual("st-id")
        expect((ftr.children[4] as B).id).toEqual("b-id")
        expect((ftr.children[5] as Em).id).toEqual("em-id")
        expect((ftr.children[6] as I).id).toEqual("i-id")

        val mainNode = root.children[5] as Main
        val art = mainNode.children[0] as Article
        expect((art.children[0] as Blockquote).footerCitation).toBeNull()
        expect((art.children[1] as Blockquote).footerCitation).toEqual("Author")
        expect((art.children[2] as CodeBlock).id).toEqual("cb-id")
        expect((art.children[3] as Pre).id).toEqual("pre-id")
        expect((art.children[4] as Code).id).toEqual("code-id")
        expect((art.children[5] as MarkdownView).id).toEqual("md-id")
        expect((art.children[6] as Badge).id).toEqual("bd-id")
        expect((art.children[7] as A).onClick).toBeNull()

        val asd = mainNode.children[1] as Aside
        expect((asd.children[0] as Label).target).toBeNull()
        expect((root.children[7] as Form).children[0] is Fieldset).toBe(true)
        expect((root.children[8] as Figure).children[0] is Figcaption).toBe(true)
        expect((root.children[9] as Details).children[0] is Summary).toBe(true)
        expect((root.children[10] as Box).id).toEqual("box-id")

        val colLayout = root.children[11] as ColumnContainer
        val autoCol = colLayout.children[0] as Column
        expect(autoCol.spec.autoWidth).toBe(true)
        expect(autoCol.id).toEqual("col-auto-id")

        expect((root.children[12] as HStack).id).toEqual("hs-id")
        expect((root.children[13] as VStack).id).toEqual("vs-id")
        expect((root.children[14] as FlexBox).id).toEqual("fb-id")
        expect((root.children[15] as ScrollView).id).toEqual("sv-id")
        expect((root.children[16] as StepScrollView).id).toEqual("ssv-id")
        expect((root.children[17] as Hr).id).toEqual("hr-id")
        expect((root.children[18] as Hr).id).toEqual("divd-id")
        expect((root.children[19] as Spacer).id).toEqual("spc-id")

        val tbl = root.children[21] as Container
        val thead = tbl.children[0] as Thead
        val tbody = tbl.children[1] as Tbody
        val tfoot = tbl.children[2] as Tfoot
        expect((thead.children[0] as Tr).children[0] is Th).toBe(true)
        expect((tbody.children[0] as Tr).children[0] is Td).toBe(true)
        expect((tfoot.children[0] as Tr).children[0] is Td).toBe(true)
    }

    it("covers DslActionAndFormBuilders and DslContentAndSurfaceBuilders remaining options and nested blocks") {
        var selectChangedValue = ""
        val host = buildDiv {
            dropdownButton(label = "Actions", classes = "dd-c", id = "dd-id") {
                addItem("run", "Run")
                addItem("stop", "Stop")
            }
            select(
                options = listOf(SelectOption("one", "One"), SelectOption("two", "Two")),
                classes = "sel-c",
                id = "sel-def-first",
                onSelectionChanged = { selectChangedValue = it }
            ) {
                option("three", "Three")
            }
            radioGroup(selectedValue = null, classes = "rg-null-c", id = "rg-null-id", onSelectionChanged = null) {
                radioButton("a", "A", checked = true, classes = "   ", id = "   ")
                radioButton("b", "B", checked = false, classes = "rb-c", id = "rb-id")
            }
            card(title = "Surface", type = BootstrapType.PRIMARY, classes = "card-c", id = "card-id") {
                p("Body")
            }
            collapsiblePanel(title = "Panel", expanded = true, classes = "cp-c", id = "cp-id") {
                p("Inner")
            }
            ul(classes = "ul-c", id = "ul-id") {
                li(text = "", active = false, classes = "li-e-c", id = "li-e-id") { +"Item0" }
                li(text = "Item1", active = true, classes = "li-f-c", id = "li-f-id")
            }
            ol(classes = "ol-c", id = "ol-id") {
                li("Step 1")
            }
            listGroup(type = BootstrapType.SECONDARY, classes = "lg-c", id = "lg-id") {
                listGroupItem(text = "", active = false, type = BootstrapType.LIGHT, classes = "lgi-e-c", id = "lgi-e-id") {
                    +"LG0"
                }
                listGroupItem(text = "LG1", active = true, type = BootstrapType.DARK, classes = "lgi-f-c", id = "lgi-f-id")
            }
            img(src = "x.png", alt = null, objectFit = ObjectFit.NONE, classes = "img-null-c", id = "img-null-id")
            imageView(src = "y.png", alt = "Preview", objectFit = ObjectFit.SCALE_DOWN, classes = "iv-c", id = "iv-id")
            dataTable(classes = "dt-c", id = "dt-id")
            masterDetailStepSelect(classes = "mdss-c", id = "mdss-id")
            horizontalCarouselSelector(classes = "hcs-c", id = "hcs-id")
            navbar(brandTitle = "Suite", classes = "nb-c", id = "nb-id")
            alert(message = "AlertMsg", type = BootstrapType.DANGER, dismissible = true, classes = "al-c", id = "al-id")
            banner(message = "BannerMsg", type = BootstrapType.INFO, classes = "bn-c", id = "bn-id")
            toast(title = "ToastTitle", message = "ToastBody", type = BootstrapType.SUCCESS, autoHideDurationMs = 2500L, classes = "ts-c", id = "ts-id")
            jumbotron(type = BootstrapType.LIGHT, classes = "jb-c", id = "jb-id") { p("Hero") }
            well(type = BootstrapType.SECONDARY, classes = "wl-c", id = "wl-id") { p("Well") }
            progressBar(progress = 0.75f, indeterminate = true, busy = true, label = "75%", classes = "pb-c", id = "pb-id")
            spinner(growStyle = true, label = "Working", classes = "spn-c", id = "spn-id")
        }

        val dd = host.children[0] as DropdownButton
        expect(dd.items.size).toEqual(2)
        expect(dd.id).toEqual("dd-id")

        val sel = host.children[1] as Select
        expect(sel.selectedValue).toEqual("one")
        expect(sel.options.size).toEqual(3)
        sel.onSelectionChanged?.invoke("two")
        expect(selectChangedValue).toEqual("two")

        val rg = host.children[2] as RadioGroup
        expect(rg.buttons.size).toEqual(2)
        expect(rg.buttons[0].id).toBeNull()
        expect(rg.buttons[1].id).toEqual("rb-id")

        expect((host.children[3] as Card).title).toEqual("Surface")
        expect((host.children[4] as CollapsiblePanel).isExpanded).toBe(true)
        expect((host.children[5] as Ul).id).toEqual("ul-id")
        expect((host.children[6] as Ol).id).toEqual("ol-id")
        expect((host.children[7] as ListGroup).children.size).toEqual(2)
        expect((host.children[8] as ImageView).fallbackText).toBeNull()
        expect((host.children[9] as ImageView).fallbackText).toEqual("Preview")
        expect((host.children[10] as Table).id).toEqual("dt-id")
        expect((host.children[11] as MasterDetailStepSelect).id).toEqual("mdss-id")
        expect((host.children[12] as HorizontalCarouselSelector).id).toEqual("hcs-id")
        expect((host.children[13] as Navbar).brandTitle).toEqual("Suite")
        val al = host.children[14] as Alert
        expect(al.messageText.text).toEqual("AlertMsg")
        expect(al.dismissible).toBe(true)
        expect((host.children[15] as Banner).message).toEqual("BannerMsg")
        val ts = host.children[16] as Toast
        expect(ts.title).toEqual("ToastTitle")
        expect(ts.autoHideDurationMs).toEqual(2500L)
        expect((host.children[17] as Jumbotron).id).toEqual("jb-id")
        expect((host.children[18] as Well).id).toEqual("wl-id")
        val pb = host.children[19] as ProgressBar
        expect(pb.progress).toEqual(0.75f)
        expect(pb.isIndeterminate).toBe(true)
        expect(pb.isBusy).toBe(true)
        expect((host.children[20] as Spinner).id).toEqual("spn-id")
    }

    it("covers DslLazyBuilders, DslMdiBuilders, HybridLayoutDsl, DslDocumentBuilders, DslStyleAndBootstrapBuilders, and MvcController") {
        val host = buildDiv {
            lazyList(orientation = Orientation.HORIZONTAL, estimatedItemExtentPx = 72f, overscanItems = 5, classes = "ll-c", id = "ll-id")
            lazyGrid(columns = 2, estimatedRowHeightPx = 120f, overscanRows = 3, classes = "lg-c", id = "lg-id")
            lazyGridTree<String>(
                treeColumns = listOf(LazyGridTreeColumn("key", "Key"), LazyGridTreeColumn("val", "Value")),
                estimatedRowHeightPx = 42f,
                overscanRows = 6,
                classes = "lgt-c",
                id = "lgt-id"
            )
            treeView<String>(estimatedRowHeightPx = 28f, overscanRows = 2, classes = "tv-c", id = "tv-id")

            mdiContainer(showWindowToolbar = true, showTaskbar = false, classes = "mdi-c", id = "mdi-id") {
                mdiWindow("mw1", title = "W1", category = "CAT", iconName = "ic1", classes = "mw-c") {
                    p("MDI Body")
                }
                mdiFragmentWindow("mw2", fragment = Wave8SampleFragment(), title = "W2", category = "CAT2", iconName = "ic2", classes = "mwf-c")
            }

            hybridColumnLayout(
                foldMode = HybridFoldMode.PIN_FIRST_COLUMN_TOP,
                tabPlacement = HybridTabPlacement.TOP_TABS,
                fullscreenPolicy = HybridFullscreenPolicy.DISABLED,
                classes = "hcl-c",
                id = "hcl-id"
            ) {
                column(id = "hc1", title = "First", classes = "hc1-c") { p("C1") }
            }
            hybridSplitNavigationLayout(inColumnMode = false, classes = "hsn-c", id = "hsn-id") {
                section(id = "hs1", title = "Sec1", icon = "ic", badge = "9", classes = "hs1-c") { p("S1") }
            }
            collapsibleBottomDockLayout(classes = "cbd-c", id = "cbd-id") {
                mainContent(classes = "mc-c") { p("Main") }
                dockContent(classes = "dc-c") { p("Dock") }
            }
            responsiveMasterDetailLayout(classes = "rmd-c", id = "rmd-id") {
                masterPane(widthPx = 280, colMd = 3, classes = "mp-c") { p("Master") }
                detailPane(colMd = 9, classes = "dp-c") { p("Detail") }
                inspectorPane(widthPx = 260, colXl = 2, classes = "ip-c") { p("Inspector") }
            }
            adaptiveNavigationScaffold(classes = "ans-c", id = "ans-id") {
                destination(id = "d1", label = "Dest1", icon = "ic_d", badge = "new", classes = "dest-c") { p("D1") }
            }
            responsiveBentoGridLayout(gapPx = 12, classes = "rbg-c", id = "rbg-id") {
                bentoCard(BentoGridItemSpec("bs", "Spec"), classes = "bs-c") { p("BS") }
                bentoCard(id = "bi", title = "Inline", classes = "bi-c") { p("BI") }
            }
            adaptiveCardContainer(cardTitle = "Card", cardMode = AdaptiveCardMode.CARD_ON_LARGE_SCREENS, classes = "acc-c", id = "acc-id")
            bookContainer(pageSize = PrintPageSize.A5, orientation = PrintPageOrientation.PORTRAIT, marginMm = 10f, documentTitle = "Notes", classes = "bk-c", id = "bk-id") {
                page(title = "P1", classes = "pg-c", id = "pg-id") { p("Page 1") }
            }
        }

        val ll = host.children[0] as LazyList
        expect(ll.orientation).toEqual(Orientation.HORIZONTAL)
        expect(ll.id).toEqual("ll-id")

        val lg = host.children[1] as LazyGrid
        expect(lg.columns).toEqual(2)
        expect(lg.id).toEqual("lg-id")

        val lgt = host.children[2] as LazyGridTree<*>
        expect(lgt.treeColumns.size).toEqual(2)
        expect(lgt.id).toEqual("lgt-id")

        val tv = host.children[3] as TreeView<*>
        expect(tv.estimatedRowHeightPx).toEqual(28f)
        expect(tv.id).toEqual("tv-id")

        val mdi = host.children[4] as MdiContainer
        expect(mdi.windows.size).toEqual(2)
        expect(mdi.windows[0].hasClass("mw-c")).toBe(true)
        expect(mdi.windows[1].hasClass("mwf-c")).toBe(true)

        expect(host.children[5] is HybridColumnContainer).toBe(true)
        expect(host.children[6] is HybridSplitNavigationContainer).toBe(true)
        expect(host.children[7] is CollapsibleBottomDockContainer).toBe(true)
        expect(host.children[8] is ResponsiveMasterDetailContainer).toBe(true)
        expect(host.children[9] is AdaptiveNavigationScaffold).toBe(true)
        expect(host.children[10] is ResponsiveBentoGridContainer).toBe(true)
        expect(host.children[11] is AdaptiveCardContainer).toBe(true)
        expect((host.children[12] as BookContainer).pages.size).toEqual(1)

        // Style/bootstrap + non-MvcModel updateModel
        val styled = buildDiv {
            style {
                cursor = CssCursor.GRAB
                important {
                    width = CssLength.px(150)
                }
            }
            bootstrap {
                display = DisplayMode.FLEX
                width = BootstrapWidth.W_50
                padding = SpacingScale.S3
            }
        }
        expect(styled.style.isImportant(CssProperty.WIDTH)).toBe(true)
        expect(styled.bootstrap.display).toEqual(DisplayMode.FLEX)

        val state = Wave8PlainState("start")
        val view = Wave8StateView(state)
        val ctrl = Wave8StateController(state, view)
        ctrl.attach()
        ctrl.updateModel { label = "updated" }
        expect(view.renderCalls).toEqual(2)
        ctrl.detach()
        view.dispose()
    }
}
