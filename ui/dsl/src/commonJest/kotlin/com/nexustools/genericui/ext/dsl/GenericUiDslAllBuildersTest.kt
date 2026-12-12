package com.nexustools.genericui.ext.dsl

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.BentoGridItemSpec
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.lazy.LazyGridTreeColumn
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.document.PrintPageOrientation
import com.nexustools.genericui.enums.document.PrintPageSize
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class PlainMvcModel(var count: Int = 0)
private class PlainMvcView(model: PlainMvcModel) : MvcView<PlainMvcModel>(model, "plain-mvc") {
    var refreshedCount = 0
    override fun Container.render() {
        refreshedCount++
        p("count=${model.count}")
    }
}
private class PlainMvcController(model: PlainMvcModel, view: PlainMvcView) : MvcController<PlainMvcModel, PlainMvcView>(model, view) {
    var attachedEvents = 0
    var detachedEvents = 0
    override fun onAttach() { attachedEvents++ }
    override fun onDetach() { detachedEvents++ }
}

private class TestMdiFragment : Fragment()

@JestSuite
val genericUiDslAllBuildersSuite: JestSuiteNode = jestSuite("GenericUiDslAllBuildersTest") {

    it("covers DslContainerBuilders, DslActionAndFormBuilders, DslContentAndSurfaceBuilders, DslTypographyBuilders, and DslStyleAndBootstrapBuilders") {
        val root = buildContainer(classes = "root-cnt", id = "root-id") {
            build(clearFirst = false) {
                header(id = "hdr") {
                    navbar(brandTitle = "Brand")
                }
                main(id = "main") {
                    section(classes = "sec") {
                        article {
                            h1("H1"); h2("H2"); h3("H3"); h4("H4"); h5("H5"); h6("H6")
                            heading(level = 2, text = "Heading")
                            p("Paragraph"); paragraph("Para2")
                            span("Span"); label("Label"); sup("Sup"); sub("Sub")
                            small("Small"); strong("Strong"); b("B"); em("Em"); i("I")
                            a(href = "https://example.com", text = "Link")
                            code("val x = 1"); pre("preformatted")
                            codeBlock("fun f() {}")
                            blockquote("Quote")
                            badge("New", type = BootstrapType.INFO)
                            markdownView("# MD")
                        }
                        aside {
                            card(title = "Card") {
                                collapsiblePanel(title = "Panel", expanded = true) {
                                    ul { li("Item A", active = true) }
                                    ol { li("Item 1") }
                                    listGroup { listGroupItem("LG Item", type = BootstrapType.PRIMARY) }
                                    img(src = "logo.png", alt = "Logo", objectFit = ObjectFit.CONTAIN)
                                    imageView(src = "alt.png", alt = "Alt")
                                    dataTable()
                                    masterDetailStepSelect()
                                    horizontalCarouselSelector()
                                    alert("Info", BootstrapType.INFO, dismissible = true)
                                    banner("Warn", BootstrapType.WARNING)
                                    toast("Toast", "Body", BootstrapType.SUCCESS)
                                    jumbotron(BootstrapType.LIGHT)
                                    well(BootstrapType.SECONDARY)
                                    progressBar(progress = 0.5f, label = "50%")
                                    spinner(growStyle = true, label = "Busy")
                                }
                            }
                        }
                    }
                    form(id = "frm") {
                        fieldset {
                            formGroup("Group") {
                                inputGroup {
                                    textInput(value = "a", placeholder = "p")
                                    textField(value = "b")
                                    styledTextField(value = "c")
                                    input(value = "d")
                                    passwordInput(value = "pw")
                                    passwordField(value = "pw2")
                                    numberInput(numericValue = 3.0)
                                    numberField(numericValue = 4.0)
                                    searchInput(query = "q")
                                    searchField(query = "q2")
                                    textArea(value = "ta")
                                    styledTextArea(value = "sta")
                                    select { option("k", "K", selected = true) }
                                    checkBox("Check", checked = true)
                                    switch("Switch", checked = false)
                                    radioGroup { radioButton("Opt", checked = true) }
                                    slider(value = 0.25)
                                    styledSlider(value = 0.5)
                                    rangeSlider(minValue = 0.25, maxValue = 0.75)
                                    compoundUnitInput(primaryUnitSuffix = "ft", secondaryUnitSuffix = "in")
                                }
                            }
                            buttonGroup {
                                button("Btn", type = BootstrapType.PRIMARY)
                                styledButton("SBtn", type = BootstrapType.SECONDARY)
                                iconButton("ic_add")
                                dropdownButton()
                            }
                        }
                    }
                    details { summary("More") }
                    figure { figcaption("Cap") }
                    container(classes = "inner-c", id = "inner-id") {
                        columnLayout(gutter = SpacingScale.S2) {
                            column(span = 6, classes = "c6", id = "col-6") { p("Col") }
                        }
                    }
                    table(classes = "tbl", id = "tbl-id") {
                        thead { tr { th("H1", id = "th1"); th { +"H2" } } }
                        tbody { tr { td("D1", id = "td1"); td { +"D2" } } }
                        tfoot { tr { td("F1"); td("F2") } }
                    }
                    box { spacer(); divider(); hr(); br(); scrollView(); stepScrollView(); hstack(); vstack(); flexBox(FlexDirection.COLUMN, JustifyContent.CENTER, AlignItems.CENTER) }
                    nav()
                    component(Container("custom"))
                }
                footer(id = "ftr")
            }
        }

        root.style {
            important {
                width = CssLength.px(800)
            }
        }
        root.bootstrap {
            padding = SpacingScale.S2
        }

        expect(root.id).toBe("root-id")
        expect(root.children.size).toBe(3)
        expect(root.style.width).toEqual(CssLength.px(800))

        // Verify clearFirst = true and non-null action/form callbacks
        var clicked = 0
        root.build(clearFirst = true) {
            button("Click", tooltipText = "Tip", onClick = { clicked++ })
            styledButton("Styled", tooltipText = "STip", onClick = { clicked++ })
            iconButton("ic_ok", onClick = { clicked++ })
            a("Link", href = "#x", onClick = { clicked++ })
            textInput(onValueChanged = {})
            passwordInput(onValueChanged = {})
            textArea(onValueChanged = {})
            styledTextField(onValueChanged = {})
            styledTextArea(onValueChanged = {})
            searchInput(onValueChanged = {})
            select(onSelectionChanged = {}) { option("a", "A") }
            checkBox("C", onCheckedChanged = {})
            switch("S", onCheckedChanged = {})
            radioGroup(selectedValue = "r1", onSelectionChanged = {}) { radioButton("r1") }
            slider(onValueChanged = {})
            styledSlider(onValueChanged = {})
        }
        expect(root.children.size).toBe(16)
        (root.children[0] as com.nexustools.genericui.component.action.Button).onClick?.invoke()
        expect(clicked).toBe(1)
    }

    it("covers DslDocumentBuilders, DslLazyBuilders, DslMdiBuilders, HybridLayoutDsl, and MvcController") {
        val root = buildDiv(classes = "root-div", id = "rd") {
            bookContainer(
                pageSize = PrintPageSize.LETTER,
                orientation = PrintPageOrientation.LANDSCAPE,
                documentTitle = "Report"
            ) {
                page(title = "Cover", classes = "cover-page", id = "p1") {
                    h1("Cover")
                }
                page(title = "Plain")
            }

            lazyList(orientation = Orientation.VERTICAL, id = "ll")
            lazyGrid(columns = 4, id = "lg")
            lazyGridTree<String>(
                treeColumns = listOf(LazyGridTreeColumn("name", "Name")),
                id = "lgt"
            )
            treeView<String>(id = "tv")

            mdiContainer(id = "mdi") {
                mdiWindow("w1", title = "Win 1", classes = "mdi-win") {
                    p("Window body")
                }
                mdiFragmentWindow("w2", fragment = TestMdiFragment(), title = "Frag Win", classes = "mdi-frag")
            }

            adaptiveCardContainer(cardTitle = "Auth", cardSubtitle = "Sign in") {
                p("Fields")
            }
            hybridColumnLayout {
                column("c1", "Col 1", classes = "hcol") { p("One") }
            }
            hybridSplitNavigationLayout {
                section("s1", "Section 1", badge = "2", classes = "hsec") { p("Sec") }
            }
            collapsibleBottomDockLayout {
                mainContent(classes = "hmc") { p("Main") }
                dockContent(classes = "hdc") { p("Dock") }
            }
            responsiveMasterDetailLayout {
                masterPane(classes = "hmp") { p("Master") }
                detailPane(classes = "hdp") { p("Detail") }
                inspectorPane(classes = "hip") { p("Inspector") }
            }
            adaptiveNavigationScaffold {
                destination("d1", "Home", classes = "hdest") { p("Home") }
            }
            responsiveBentoGridLayout {
                bentoCard("b1", title = "Card 1", classes = "hb1") { p("Bento") }
                bentoCard(BentoGridItemSpec("b2", "Card 2"), classes = "hb2") { p("Bento 2") }
            }
        }

        val standaloneTree = buildLazyGridTree<String>(classes = "tree-cls", id = "standalone-tree")
        expect(standaloneTree.id).toBe("standalone-tree")
        expect(standaloneTree.hasClass("tree-cls")).toBe(true)
        expect(root.children.size).toBe(13)

        // Plain non-MvcModel fallback path in MvcController + bindModel/dispose/attach/detach
        val model = PlainMvcModel(1)
        val view = PlainMvcView(model)
        val controller = PlainMvcController(model, view)
        controller.attach()
        controller.attach()
        expect(controller.isAttached).toBe(true)
        expect(controller.attachedEvents).toBe(1)
        expect(view.refreshedCount).toBe(1)

        controller.updateModel { count = 5 }
        expect(model.count).toBe(5)
        expect(view.refreshedCount).toBe(2)

        view.bindModel(PlainMvcModel(9))
        expect(view.refreshedCount).toBe(3)

        controller.detach()
        controller.detach()
        expect(controller.isAttached).toBe(false)
        expect(controller.detachedEvents).toBe(1)
        view.dispose()
    }
}
